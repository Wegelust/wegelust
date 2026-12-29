package de.wegelust.gpx;

import de.wegelust.analysis.RideTimes;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.NewRecording;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.tour.TourRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.UUID;

@Service
public class GpxImportService {

	/** Far more than any device writes into one file. */
	private static final int MAX_TRACKS = 500;
	private static final int MAX_PLACES = 1000;
	/** The same as when a tour is saved. */
	private static final int MAX_NAME_LENGTH = 200;

	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final StorageUsage storage;
	/** One import after the other for each user, so that several at the same time do not share the space that is left. */
	private final Lock[] importing = Stream.generate(ReentrantLock::new).limit(64).toArray(Lock[]::new);

	GpxImportService(TourRepository tours, RecordingRepository recordings, StorageUsage storage) {
		this.tours = tours;
		this.recordings = recordings;
		this.storage = storage;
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
		List<String> failed = new ArrayList<>();
		List<String> tooMuch = new ArrayList<>();
		for (int i = 0; i < files.size(); i++) {
			MultipartFile file = files.get(i);
			String fileName = fileName(file);
			if (!storage.fits(userId, file.getSize())) {
				tooMuch.add(fileName);
				continue;
			}
			byte[] content;
			GpxFile gpx;
			try {
				content = file.getBytes();
				gpx = Gpx.read(new ByteArrayInputStream(content));
			} catch (IOException | GpxException e) {
				failed.add(fileName);
				continue;
			}
			List<RememberedPoi> pois = PoiPlaces.toPois(gpx.places()).stream().map(GpxImportService::withUniqueId).toList();
			if (gpx.tracks().stream().anyMatch(track -> Geo.isTooLong(track.coordinates()))) {
				failed.add(fileName);
				continue;
			}
			if (gpx.tracks().isEmpty() || gpx.tracks().size() > MAX_TRACKS || pois.size() > MAX_PLACES) {
				failed.add(fileName);
				continue;
			}
			// otherwise a small file with many tracks would need a lot of space
			byte[] original = gpx.tracks().size() == 1 ? content : null;
			for (GpxTrack track : gpx.tracks()) {
				if (!storage.fits(userId, 0)) {
					tooMuch.add(fileName);
					break;
				}
				String name = chosenName == null ? name(track, fileName) : chosenName;
				Optional<Long> id = switch (types.get(i)) {
					case PLANNED -> storeTour(userId, name, bikes.get(i), pois, track.coordinates());
					case RIDDEN -> storeRecording(userId, name, bikes.get(i), track, original);
				};
				if (id.isEmpty()) {
					duplicates++;
				} else if (types.get(i) == ImportType.PLANNED) {
					importedTours.add(id.get());
				} else {
					importedRecordings.add(id.get());
				}
			}
		}
		return new ImportResult(importedTours, importedRecordings, duplicates, failed, tooMuch);
	}

	/** Tours share places with the same id, but those of different files have nothing in common. */
	private static RememberedPoi withUniqueId(RememberedPoi poi) {
		return new RememberedPoi("gpx/" + UUID.randomUUID(), poi.type(), poi.name(), poi.openingHours(), poi.website(),
			poi.lon(), poi.lat());
	}

	/** A ride that comes with the application instead of from the user. */
	public void importRide(long userId, Bike bike, byte[] content) {
		GpxTrack track = Gpx.read(new ByteArrayInputStream(content)).tracks().getFirst();
		storeRecording(userId, name(track, "GPX"), bike, track, content);
	}

	/** What an import of the file would store, without doing so. */
	public Preview preview(MultipartFile file) {
		GpxFile gpx;
		try {
			gpx = Gpx.read(new ByteArrayInputStream(file.getBytes()));
		} catch (IOException e) {
			throw new GpxException("Not a readable GPX file", e);
		}
		if (gpx.tracks().isEmpty()) {
			throw new GpxException("No track in the GPX file");
		}
		GpxTrack track = gpx.tracks().getFirst();
		List<Coordinate> line = track.coordinates();
		if (Geo.isTooLong(line)) {
			throw new GpxException("The track is too long");
		}
		return new Preview(gpx.tracks().size(), name(track, fileName(file)),
			track.startedAt() == null ? ImportType.PLANNED : ImportType.RIDDEN, line, Geo.length(line), Geo.ascent(line),
			PoiPlaces.toPois(gpx.places()));
	}

	private static String fileName(MultipartFile file) {
		return file.getOriginalFilename() == null ? "GPX" : file.getOriginalFilename();
	}

	private static String name(GpxTrack track, String fileName) {
		String name = track.name() == null || track.name().isBlank() ? fileName.replaceFirst("(?i)\\.gpx$", "") : track.name();
		return name.codePointCount(0, name.length()) <= MAX_NAME_LENGTH ? name : name.substring(0, name.offsetByCodePoints(0, MAX_NAME_LENGTH));
	}

	/** Makes a plan from a ride, to ride it again. If there already is one, that is the result. */
	public long planFrom(long userId, Recording recording) {
		storage.check(userId);
		return storeTour(userId, recording.name(), recording.bike(), List.of(), recording.coordinates())
			.or(() -> tours.findImported(userId, hash(recording.coordinates(), null)))
			.orElseThrow();
	}

	private Optional<Long> storeTour(long userId, String name, Bike bike, List<RememberedPoi> pois, List<Coordinate> line) {
		return tours.insertImported(userId, name, bike, pois, line, Geo.length(line), Geo.ascent(line), hash(line, null));
	}

	private Optional<Long> storeRecording(long userId, String name, Bike bike, GpxTrack track, byte @Nullable [] content) {
		List<Coordinate> line = track.coordinates();
		return recordings.insert(userId, new NewRecording(name, bike, track.startedAt(), line, track.times(), Geo.length(line),
			Geo.ascent(line), RideTimes.of(line, track.times()).map(RideTimes::moving).orElse(null), content,
			// the same way ridden on two days is not a duplicate
			hash(line, String.valueOf(track.startedAt()))));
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
	 */
	public record Preview(int trackCount, String name, ImportType type, List<Coordinate> coordinates,
						  double distanceMeters, double ascentMeters, List<RememberedPoi> pois) {
	}

	/**
	 * Shown after a redirect, until then it is kept in the session.
	 *
	 * @param tours   ids of the imported tours, likewise for recordings
	 * @param tooMuch files for which there was no space left
	 */
	public record ImportResult(List<Long> tours, List<Long> recordings, int duplicates, List<String> failed,
							   List<String> tooMuch) implements Serializable {
	}
}
