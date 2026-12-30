package de.wegelust.region;

import de.wegelust.WegelustProperties;
import de.wegelust.poi.PlaceRepository;
import de.wegelust.poi.PoiProvider.Place;
import de.wegelust.region.Geofabrik.Extract;
import de.wegelust.region.Region.State;
import de.wegelust.trail.TrailRepository;
import de.wegelust.trail.TrailWay;
import jakarta.annotation.PreDestroy;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Imports places and trails from extracts of OpenStreetMap, one region after the other. */
@Service
public class RegionService {

	private static final Logger LOG = LoggerFactory.getLogger(RegionService.class);

	private static final String EXTRACT = "extract.osm.pbf";
	private static final String PLACES = "places.osm.pbf";
	private static final int BATCH = 1000;

	private final Geofabrik geofabrik;
	private final Osmium osmium;
	private final RegionRepository regions;
	private final PlaceRepository places;
	private final TrailRepository trails;
	private final PlaceReader reader;
	private final WegelustProperties.Places properties;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(
		Thread.ofPlatform().name("region-import").daemon().factory());
	private volatile @Nullable Running running;
	private volatile boolean closed;

	RegionService(Geofabrik geofabrik, Osmium osmium, RegionRepository regions, PlaceRepository places,
				  TrailRepository trails, JsonMapper mapper, WegelustProperties properties) {
		this.geofabrik = geofabrik;
		this.osmium = osmium;
		this.regions = regions;
		this.places = places;
		this.trails = trails;
		this.reader = new PlaceReader(mapper);
		this.properties = properties.places();
	}

	/** The default regions are only imported at the first start, so removed ones do not come back. */
	@EventListener(ApplicationReadyEvent.class)
	void start() {
		if (regions.requestDefaults() && regions.findAll().isEmpty()) {
			// their names are not known until the directory has been loaded
			properties.defaultRegions().forEach(id -> regions.request(id, id));
		}
		worker.execute(this::importWaiting);
	}

	/** Loads the current data of all regions. */
	@Scheduled(cron = "${wegelust.places.update-cron}", zone = "${wegelust.time-zone}")
	void updateAll() {
		regions.requestAll();
		worker.execute(this::importWaiting);
	}

	public List<Region> findAll() {
		return regions.findAll();
	}

	/** What can be imported, sorted by name. */
	public List<Available> available() {
		return geofabrik.extracts().stream().map(extract -> new Available(extract.id(), extract.name())).toList();
	}

	/** Imports a region or updates it, as soon as those before it are complete. */
	public void request(String id) {
		Extract extract = geofabrik.find(id).orElseThrow(() -> new RegionException("Diese Region gibt es bei Geofabrik nicht.", null));
		regions.request(extract.id(), extract.name());
		worker.execute(this::importWaiting);
	}

	/** Also ends its import. */
	public void remove(String id) {
		regions.delete(id);
		Running current = running;
		if (current != null && current.id.equals(id)) {
			current.cancelled = true;
		}
	}

	/** Of the running import, empty if there is none. */
	public Optional<Progress> progress() {
		Running current = running;
		return current == null ? Optional.empty() : Optional.of(new Progress(current.id, current.step, current.done));
	}

	private void importWaiting() {
		regions.requestInterrupted();
		Optional<Region> next;
		while (!closed && (next = regions.findNext()).isPresent()) {
			importRegion(next.get().id());
		}
	}

	private void importRegion(String id) {
		Running current = new Running(id);
		running = current;
		long startedAt = System.nanoTime();
		LOG.info("Importing the places of {}", id);
		try {
			regions.setState(id, State.RUNNING, null);
			importPlaces(current);
			if (!current.cancelled) {
				LOG.info("Imported the places of {} in {} s", id, Duration.ofNanos(System.nanoTime() - startedAt).toSeconds());
			}
		} catch (IOException | RuntimeException | Error e) {
			if (current.isCancelled()) {
				// begins again after the restart, or the region has been removed
				return;
			}
			LOG.warn("Could not import the places of {}", id, e);
			regions.setState(id, State.FAILED, e instanceof RegionException ? e.getMessage()
				: "Schritt „" + current.step.label() + "“ ist fehlgeschlagen. Einzelheiten stehen im Log der Anwendung.");
		} finally {
			running = null;
			deleteFiles();
		}
	}

	private void importPlaces(Running current) throws IOException {
		Path directory = Files.createDirectories(properties.directory()).toRealPath();
		deleteFiles();
		Extract extract = geofabrik.find(current.id)
			.orElseThrow(() -> new RegionException("Diese Region gibt es bei Geofabrik nicht.", null));
		regions.rename(extract.id(), extract.name());
		long size = geofabrik.size(extract);
		long free = Files.getFileStore(directory).getUsableSpace();
		if (free < size + properties.reserve().toBytes()) {
			throw new RegionException("Zu wenig Platz: Der Auszug hat %s, frei sind %s. %s müssen übrig bleiben."
				.formatted(gigabytes(size), gigabytes(free), gigabytes(properties.reserve().toBytes())), null);
		}
		String outline = geofabrik.outline(extract);
		Outline.parse(outline);
		geofabrik.download(extract, size, directory.resolve(EXTRACT), done -> current.done = done, current::isCancelled);
		if (current.isCancelled()) {
			return;
		}

		current.start(Step.FILTER);
		Instant dataFrom = instant(osmium.timestamp(directory, EXTRACT));
		osmium.filter(directory, EXTRACT, PLACES, current::isCancelled);
		Files.deleteIfExists(directory.resolve(EXTRACT));

		current.start(Step.READ);
		places.clearCollected();
		trails.clearCollected();
		List<Place> batch = new ArrayList<>();
		List<TrailWay> trailBatch = new ArrayList<>();
		osmium.export(directory, PLACES, feature -> {
			reader.read(feature).forEach(batch::add);
			if (batch.size() >= BATCH) {
				places.collect(batch);
				batch.clear();
			}
			reader.readTrail(feature).ifPresent(trailBatch::add);
			if (trailBatch.size() >= BATCH) {
				trails.collect(trailBatch);
				trailBatch.clear();
			}
		}, current::isCancelled);
		places.collect(batch);
		trails.collect(trailBatch);

		current.start(Step.STORE);
		// what was read until it was cancelled is incomplete
		if (!current.isCancelled()) {
			regions.complete(current.id, outline, dataFrom);
		}
		places.clearCollected();
		trails.clearCollected();
	}

	private void deleteFiles() {
		for (String file : List.of(EXTRACT, PLACES)) {
			try {
				Files.deleteIfExists(properties.directory().resolve(file));
			} catch (IOException e) {
				LOG.warn("Could not delete {}", file, e);
			}
		}
	}

	private static @Nullable Instant instant(String timestamp) {
		try {
			return Instant.parse(timestamp);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	private static String gigabytes(long bytes) {
		return Math.ceilDiv(bytes, DataSize.ofGigabytes(1).toBytes()) + " GB";
	}

	@PreDestroy
	void close() {
		closed = true;
		worker.shutdownNow();
		try {
			// ends osmium
			worker.awaitTermination(10, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private final class Running {

		private final String id;
		private volatile Step step = Step.DOWNLOAD;
		private volatile double done;
		private volatile boolean cancelled;

		private Running(String id) {
			this.id = id;
		}

		private void start(Step next) {
			step = next;
			done = 0;
		}

		private boolean isCancelled() {
			return cancelled || closed;
		}
	}

	public enum Step {
		DOWNLOAD("Herunterladen"), FILTER("POIs heraussuchen"), READ("POIs lesen"), STORE("Speichern");

		private final String label;

		Step(String label) {
			this.label = label;
		}

		public String label() {
			return label;
		}
	}

	/** @param done part of the download, from 0 to 1. The other steps do not tell. */
	public record Progress(String region, Step step, double done) {
	}

	/** @param name with those of the regions it is part of */
	public record Available(String id, String name) {
	}
}
