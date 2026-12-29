package de.wegelust.gpx;

import de.wegelust.WegelustProperties;
import de.wegelust.analysis.RideTimes;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.highlight.Highlight;
import de.wegelust.highlight.HighlightRepository;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.NewRecording;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingRepository.Overlap;
import de.wegelust.recording.RecordingSources;
import de.wegelust.recording.SameRide;
import de.wegelust.routing.Bike;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSources;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class GpxImportService {

	/** Far more than any device writes into one file. */
	private static final int MAX_TRACKS = 500;
	private static final int MAX_PLACES = 1000;
	/** The same as when a tour is saved. */
	private static final int MAX_NAME_LENGTH = 200;
	/** Devices and Garmin Connect name their files after numbers, such as 24870663294_ACTIVITY or 2026-10-27-15-17-23. */
	private static final Pattern MEANINGLESS_NAME = Pattern.compile("[\\dA-Z_-]+");
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.uuuu");

	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final HighlightRepository highlights;
	private final TourSources tourSources;
	private final RecordingSources recordingSources;
	private final StorageUsage storage;
	private final ZoneId timeZone;
	/** One import after the other for each user, so that several at the same time do not share the space that is left. */
	private final Lock[] importing = Stream.generate(ReentrantLock::new).limit(64).toArray(Lock[]::new);

	GpxImportService(TourRepository tours, RecordingRepository recordings, HighlightRepository highlights, TourSources tourSources,
					 RecordingSources recordingSources, StorageUsage storage, WegelustProperties properties) {
		this.tours = tours;
		this.recordings = recordings;
		this.highlights = highlights;
		this.tourSources = tourSources;
		this.recordingSources = recordingSources;
		this.storage = storage;
		this.timeZone = properties.timeZone();
	}

	/**
	 * One unreadable file does not prevent the import of the others.
	 *
	 * @param types      one for each file
	 * @param bikes      one for each file
	 * @param chosenName used instead of the name in the file, null to keep that
	 */
	public ImportResult importFiles(long userId, List<MultipartFile> files, List<ImportType> types, List<Bike> bikes,
									@Nullable String chosenName) {
		if (files.size() != types.size() || files.size() != bikes.size()) {
			throw new IllegalArgumentException("Every file needs a type and a bike");
		}
		Lock lock = importing[(int) (userId % importing.length)];
		lock.lock();
		try {
			return importOneByOne(userId, files, types, bikes, chosenName);
		} finally {
			lock.unlock();
		}
	}

	private ImportResult importOneByOne(long userId, List<MultipartFile> files, List<ImportType> types, List<Bike> bikes,
										@Nullable String chosenName) {
		List<Long> importedTours = new ArrayList<>();
		List<Long> importedRecordings = new ArrayList<>();
		int duplicates = 0;
		int replaced = 0;
		List<String> failed = new ArrayList<>();
		List<String> tooMuch = new ArrayList<>();
		for (int i = 0; i < files.size(); i++) {
			MultipartFile file = files.get(i);
			String fileName = fileName(file);
			if (!storage.fits(userId, file.getSize())) {
				tooMuch.add(fileName);
				continue;
			}
			UploadedFile upload;
			try {
				upload = UploadedFile.read(file.getBytes());
			} catch (IOException | GpxException e) {
				failed.add(fileName);
				continue;
			}
			// a ZIP file is smaller than what is stored
			if (!storage.fits(userId, upload.content().length)) {
				tooMuch.add(fileName);
				continue;
			}
			GpxFile gpx = upload.gpx();
			List<RememberedPoi> pois = PoiPlaces.toPois(gpx.places()).stream().map(GpxImportService::withUniqueId).toList();
			List<Highlight> recommended = PoiPlaces.toHighlights(gpx.places());
			if (gpx.tracks().stream().anyMatch(track -> Geo.isTooLong(track.coordinates()))) {
				failed.add(fileName);
				continue;
			}
			if (gpx.tracks().isEmpty() || gpx.tracks().size() > MAX_TRACKS || gpx.places().size() > MAX_PLACES) {
				failed.add(fileName);
				continue;
			}
			// otherwise a small file with many tracks would need a lot of space
			byte[] original = gpx.tracks().size() == 1 ? upload.content() : null;
			for (GpxTrack track : gpx.tracks()) {
				if (!storage.fits(userId, 0)) {
					tooMuch.add(fileName);
					break;
				}
				String name = chosenName == null ? name(gpx, track, fileName) : chosenName;
				if (types.get(i) == ImportType.PLANNED) {
					Stored stored = storeTour(userId, name, bikes.get(i), pois, recommended, track.coordinates());
					if (stored.outcome() == Outcome.NEW) {
						importedTours.add(stored.id());
					} else {
						duplicates++;
					}
					rememberTour(userId, gpx, stored.id(), track);
					continue;
				}
				Stored stored = storeRecording(userId, name, bikes.get(i), track, recommended, original, upload.fit());
				rememberRecording(userId, gpx, stored.id(), track);
				switch (stored.outcome()) {
					case NEW -> importedRecordings.add(stored.id());
					case DUPLICATE -> duplicates++;
					case REPLACED -> {
						replaced++;
						if (chosenName != null) {
							recordings.rename(userId, stored.id(), chosenName);
						}
					}
				}
			}
		}
		return new ImportResult(importedTours, importedRecordings, duplicates, replaced, failed, tooMuch);
	}

	/** Tours share places with the same id, but those of different files have nothing in common. */
	private static RememberedPoi withUniqueId(RememberedPoi poi) {
		return new RememberedPoi("gpx/" + UUID.randomUUID(), poi.type(), poi.name(), poi.openingHours(), poi.website(),
			poi.lon(), poi.lat());
	}

	/**
	 * A ride that is fetched from another service.
	 *
	 * @param content a file like the ones that can be uploaded
	 * @param name    null to use the date
	 * @throws GpxException         if the file is not readable
	 * @throws StorageFullException if there is no space left
	 */
	public Stored importFromDevice(long userId, byte[] content, @Nullable String name, Bike bike) {
		UploadedFile file = UploadedFile.read(content);
		if (file.gpx().tracks().size() != 1) {
			throw new GpxException("Not exactly one track");
		}
		GpxTrack track = file.gpx().tracks().getFirst();
		if (Geo.isTooLong(track.coordinates())) {
			throw new GpxException("The track is too long");
		}
		Lock lock = importing[(int) (userId % importing.length)];
		lock.lock();
		try {
			if (!storage.fits(userId, file.content().length)) {
				throw new StorageFullException();
			}
			String shortName = name(file.gpx(), new GpxTrack(name == null || name.isBlank() ? null : name, track.coordinates(), track.times()), "0");
			return storeRecording(userId, shortName, file.bike() == null ? bike : file.bike(), track,
				PoiPlaces.toHighlights(file.gpx().places()), file.content(), file.fit());
		} finally {
			lock.unlock();
		}
	}

	/**
	 * A file that komootgpx has exported. What has been imported before stays as it is, unless the user decides otherwise.
	 *
	 * @param force also if it has been deleted here or changed at Komoot since the last import
	 * @throws GpxException         if the file is not readable or does not come from Komoot
	 * @throws StorageFullException if there is no space left
	 */
	public KomootImport importFromKomoot(long userId, byte[] content, ImportType type, Bike bike, boolean force) {
		UploadedFile file = UploadedFile.read(content);
		GpxFile gpx = file.gpx();
		if (gpx.komootId() == null || gpx.tracks().size() != 1 || gpx.places().size() > MAX_PLACES) {
			throw new GpxException("Not a tour of Komoot");
		}
		GpxTrack track = gpx.tracks().getFirst();
		if (Geo.isTooLong(track.coordinates())) {
			throw new GpxException("The track is too long");
		}
		String hash = hash(track.coordinates(), null);
		Lock lock = importing[(int) (userId % importing.length)];
		lock.lock();
		try {
			KomootTour known = findKomootTour(userId, gpx.komootId()).orElse(null);
			if (known != null && !force) {
				return new KomootImport(known.id() == null ? KomootOutcome.DELETED
					: hash.equals(known.hash()) ? KomootOutcome.KNOWN : KomootOutcome.CHANGED, known.type(), known.id());
			}
			if (!storage.fits(userId, file.content().length)) {
				throw new StorageFullException();
			}
			String name = name(gpx, track, gpx.komootId());
			List<RememberedPoi> pois = PoiPlaces.toPois(gpx.places()).stream().map(GpxImportService::withUniqueId).toList();
			List<Highlight> recommended = PoiPlaces.toHighlights(gpx.places());
			boolean replace = known != null && known.id() != null;
			ImportType kind = replace ? known.type() : type;
			Stored stored;
			if (kind == ImportType.PLANNED) {
				stored = replace ? replaceTour(userId, known.id(), pois, recommended, track.coordinates())
					: storeTour(userId, name, bike, pois, recommended, track.coordinates());
				rememberTour(userId, gpx, stored.id(), track);
			} else {
				stored = replace ? replaceRecording(userId, known.id(), name, bike, track, recommended, file.content())
					: storeRecording(userId, name, bike, track, recommended, file.content(), false);
				rememberRecording(userId, gpx, stored.id(), track);
			}
			return new KomootImport(KomootOutcome.valueOf(stored.outcome().name()), kind, stored.id());
		} finally {
			lock.unlock();
		}
	}

	/** Also if it has been deleted here. */
	public Optional<KomootTour> findKomootTour(long userId, String komootId) {
		return Stream.concat(
				tourSources.find(userId, TourSources.Source.KOMOOT, komootId).map(GpxImportService::toKomootTour).stream(),
				recordingSources.find(userId, RecordingSources.Source.KOMOOT, komootId).map(GpxImportService::toKomootTour).stream())
			// it may have been imported as a plan first, and later as a ride
			.min(Comparator.comparing(tour -> tour.id() == null));
	}

	/** The tours of Komoot that have already been imported, also those that have been deleted here. */
	public List<KomootTour> findKomootTours(long userId) {
		return Stream.concat(tourSources.findAll(userId, TourSources.Source.KOMOOT).stream().map(GpxImportService::toKomootTour),
			recordingSources.findAll(userId, RecordingSources.Source.KOMOOT).stream().map(GpxImportService::toKomootTour)).toList();
	}

	private static KomootTour toKomootTour(TourSources.Known known) {
		return new KomootTour(known.externalId(), ImportType.PLANNED, known.tourId(), known.contentHash());
	}

	private static KomootTour toKomootTour(RecordingSources.Known known) {
		return new KomootTour(known.externalId(), ImportType.RIDDEN, known.recordingId(), known.contentHash());
	}

	private void rememberTour(long userId, GpxFile gpx, long id, GpxTrack track) {
		if (gpx.komootId() != null) {
			tourSources.remember(userId, TourSources.Source.KOMOOT, gpx.komootId(), id, hash(track.coordinates(), null));
		}
	}

	private void rememberRecording(long userId, GpxFile gpx, long id, GpxTrack track) {
		if (gpx.komootId() != null) {
			recordingSources.remember(userId, RecordingSources.Source.KOMOOT, gpx.komootId(), id, hash(track.coordinates(), null));
		}
	}

	/** A ride that comes with the application instead of from the user. */
	public void importRide(long userId, Bike bike, byte[] content) {
		GpxFile gpx = UploadedFile.read(content).gpx();
		GpxTrack track = gpx.tracks().getFirst();
		storeRecording(userId, name(gpx, track, "GPX"), bike, track, PoiPlaces.toHighlights(gpx.places()), content, false);
	}

	/** What an import of the file would store, without doing so. */
	public Preview preview(MultipartFile file) {
		UploadedFile upload;
		try {
			upload = UploadedFile.read(file.getBytes());
		} catch (IOException e) {
			throw new GpxException("Not a readable GPX file", e);
		}
		GpxFile gpx = upload.gpx();
		if (gpx.tracks().isEmpty()) {
			throw new GpxException("No track in the GPX file");
		}
		GpxTrack track = gpx.tracks().getFirst();
		List<Coordinate> line = track.coordinates();
		if (Geo.isTooLong(line)) {
			throw new GpxException("The track is too long");
		}
		return new Preview(gpx.tracks().size(), name(gpx, track, fileName(file)),
			gpx.isRidden(track) ? ImportType.RIDDEN : ImportType.PLANNED, upload.bike(), line, Geo.length(line), Geo.ascent(line),
			PoiPlaces.toPois(gpx.places()), PoiPlaces.toHighlights(gpx.places()));
	}

	private static String fileName(MultipartFile file) {
		return file.getOriginalFilename() == null ? "GPX" : file.getOriginalFilename();
	}

	private String name(GpxFile gpx, GpxTrack track, String fileName) {
		String given = gpx.nameOf(track);
		String name = given == null || given.isBlank() ? fileName.replaceFirst("(?i)\\.(gpx|fit|zip)$", "") : given;
		Instant startedAt = track.startedAt();
		if (track.name() == null && startedAt != null && MEANINGLESS_NAME.matcher(name).matches()) {
			return "Fahrt vom " + DAY.format(startedAt.atZone(timeZone));
		}
		return name.codePointCount(0, name.length()) <= MAX_NAME_LENGTH ? name : name.substring(0, name.offsetByCodePoints(0, MAX_NAME_LENGTH));
	}

	/** Makes a plan from a ride, to ride it again. If there already is one, that is the result. */
	public long planFrom(long userId, Recording recording) {
		storage.check(userId);
		long id = storeTour(userId, recording.name(), recording.bike(), List.of(), List.of(), recording.coordinates()).id();
		highlights.copyToTour(userId, recording.id(), id);
		return id;
	}

	private Stored storeTour(long userId, String name, Bike bike, List<RememberedPoi> pois, List<Highlight> recommended,
							 List<Coordinate> line) {
		String hash = hash(line, null);
		Optional<Long> inserted = tours.insertImported(userId, name, bike, pois, line, Geo.length(line), Geo.ascent(line), hash);
		long id = inserted.or(() -> tours.findImported(userId, hash)).orElseThrow();
		highlights.addToTour(userId, id, recommended);
		return new Stored(inserted.isPresent() ? Outcome.NEW : Outcome.DUPLICATE, id);
	}

	private Stored replaceTour(long userId, long id, List<RememberedPoi> pois, List<Highlight> recommended, List<Coordinate> line) {
		String hash = hash(line, null);
		// it may have been changed into a tour that is already there
		long target = tours.findImported(userId, hash).orElse(id);
		if (target == id) {
			tours.replaceImported(userId, id, pois, line, Geo.length(line), Geo.ascent(line), hash);
			highlights.replaceInTour(userId, id, recommended);
			return new Stored(Outcome.REPLACED, id);
		}
		highlights.addToTour(userId, target, recommended);
		return new Stored(Outcome.DUPLICATE, target);
	}

	private Stored replaceRecording(long userId, long id, String name, Bike bike, GpxTrack track, List<Highlight> recommended,
									byte[] content) {
		NewRecording recording = newRecording(name, bike, track, content, false);
		long target = recordings.findByHash(userId, recording.hash()).orElse(id);
		// the recording of the device is the better one
		boolean replace = target == id && recordings.findFit(userId, id).isEmpty();
		if (replace) {
			recordings.replace(userId, id, recording);
		}
		highlights.addToRecording(userId, target, recommended);
		return new Stored(replace ? Outcome.REPLACED : Outcome.DUPLICATE, target);
	}

	/** @param content the file, null if it contains other tracks as well */
	private Stored storeRecording(long userId, String name, Bike bike, GpxTrack track, List<Highlight> recommended,
								  byte @Nullable [] content, boolean fit) {
		Stored stored = storeRecording(userId, newRecording(name, bike, track, content, fit), fit);
		highlights.addToRecording(userId, stored.id(), recommended);
		return stored;
	}

	private static NewRecording newRecording(String name, Bike bike, GpxTrack track, byte @Nullable [] content, boolean fit) {
		List<Coordinate> line = track.coordinates();
		return new NewRecording(name, bike, track.startedAt(), line, track.times(), Geo.length(line),
			Geo.ascent(line), RideTimes.of(line, track.times()).map(RideTimes::moving).orElse(null),
			fit ? null : content, fit ? content : null,
			// the same way ridden on two days is not a duplicate
			hash(line, String.valueOf(track.startedAt())));
	}

	private Stored storeRecording(long userId, NewRecording recording, boolean fit) {
		Optional<Long> identical = recordings.findByHash(userId, recording.hash());
		if (identical.isPresent()) {
			return new Stored(Outcome.DUPLICATE, identical.get());
		}
		List<Overlap> same = findSameRide(userId, recording);
		if (same.isEmpty()) {
			return new Stored(Outcome.NEW, recordings.insert(userId, recording).orElseThrow());
		}
		// Several ones could be the parts of this ride, and each of them may have its own name.
		long id = same.getFirst().id();
		if (same.size() == 1) {
			double meters = recordings.findById(userId, id).orElseThrow().distanceMeters();
			if (SameRide.isBetter(recording.distanceMeters(), fit, meters, same.getFirst().fit())) {
				recordings.replace(userId, id, recording);
				return new Stored(Outcome.REPLACED, id);
			}
		}
		return new Stored(Outcome.DUPLICATE, id);
	}

	/** Another device may have recorded the same ride, or another service has changed the file. */
	private List<Overlap> findSameRide(long userId, NewRecording recording) {
		Instant start = recording.startedAt();
		Instant end = recording.endedAt();
		if (start == null || end == null || !end.isAfter(start)) {
			return List.of();
		}
		return recordings.findOverlapping(userId, start, end).stream()
			.filter(overlap -> recordings.findById(userId, overlap.id())
				.filter(other -> SameRide.isSame(recording.coordinates(), recording.times(), other.coordinates(), other.times(),
					overlap.from(), overlap.until()))
				.isPresent())
			.toList();
	}

	public enum Outcome {
		NEW, DUPLICATE, REPLACED
	}

	/** The first three as for other files. */
	public enum KomootOutcome {
		NEW, DUPLICATE, REPLACED,
		/** Has been imported before, nothing has changed. */
		KNOWN,
		/** Has been imported before, but the line in the file is another one now. */
		CHANGED,
		/** Has been imported before and was deleted here. */
		DELETED
	}

	/** @param id of the tour or recording, null if it has been deleted */
	public record KomootImport(KomootOutcome outcome, ImportType type, @Nullable Long id) {
	}

	/**
	 * @param id   of the tour or recording, null if it has been deleted
	 * @param hash of the line at the last import
	 */
	public record KomootTour(String komootId, ImportType type, @Nullable Long id, @Nullable String hash) {
	}

	/** @param id of the new tour or recording, or the one that already was there */
	public record Stored(Outcome outcome, long id) {
	}

	private static String hash(List<Coordinate> line, @Nullable String start) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			if (start != null) {
				digest.update(start.getBytes(StandardCharsets.UTF_8));
			}
			for (Coordinate point : line) {
				digest.update(String.format(Locale.ROOT, "%.5f,%.5f;", point.lon(), point.lat())
					.getBytes(StandardCharsets.UTF_8));
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public enum ImportType {
		PLANNED, RIDDEN
	}

	/**
	 * The first track of a file.
	 *
	 * @param trackCount how many the file contains
	 * @param type       what the track probably is, a ride has times
	 * @param bike       null if the file does not tell
	 */
	public record Preview(int trackCount, String name, ImportType type, @Nullable Bike bike, List<Coordinate> coordinates,
						  double distanceMeters, double ascentMeters, List<RememberedPoi> pois, List<Highlight> highlights) {
	}

	/**
	 * Shown after a redirect, until then it is kept in the session.
	 *
	 * @param tours    ids of the imported tours, likewise for recordings
	 * @param replaced how many existing recordings got a better track of the same ride
	 * @param tooMuch  files for which there was no space left
	 */
	public record ImportResult(List<Long> tours, List<Long> recordings, int duplicates, int replaced, List<String> failed,
							   List<String> tooMuch) implements Serializable {
	}
}
