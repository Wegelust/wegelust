package de.radtour.gpx;

import de.radtour.analysis.RideTimes;
import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
import de.radtour.recording.NewRecording;
import de.radtour.recording.Recording;
import de.radtour.recording.RecordingRepository;
import de.radtour.tour.TourRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class GpxImportService {

	private final TourRepository tours;
	private final RecordingRepository recordings;

	GpxImportService(TourRepository tours, RecordingRepository recordings) {
		this.tours = tours;
		this.recordings = recordings;
	}

	/**
	 * One unreadable file does not prevent the import of the others.
	 *
	 * @param types one for each file
	 */
	public ImportResult importFiles(List<MultipartFile> files, List<ImportType> types) {
		if (files.size() != types.size()) {
			throw new IllegalArgumentException("Every file needs a type");
		}
		List<Long> importedTours = new ArrayList<>();
		List<Long> importedRecordings = new ArrayList<>();
		int duplicates = 0;
		List<String> failed = new ArrayList<>();
		for (int i = 0; i < files.size(); i++) {
			MultipartFile file = files.get(i);
			String fileName = file.getOriginalFilename() == null ? "GPX" : file.getOriginalFilename();
			byte[] content;
			List<GpxTrack> tracks;
			try {
				content = file.getBytes();
				tracks = Gpx.read(new ByteArrayInputStream(content));
			} catch (IOException | GpxException e) {
				failed.add(fileName);
				continue;
			}
			if (tracks.isEmpty()) {
				failed.add(fileName);
			}
			for (GpxTrack track : tracks) {
				String name = track.name() == null || track.name().isBlank()
					? fileName.replaceFirst("(?i)\\.gpx$", "")
					: track.name();
				Optional<Long> id = switch (types.get(i)) {
					case PLANNED -> storeTour(name, track.coordinates());
					case RIDDEN -> storeRecording(name, track, content);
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
		return new ImportResult(importedTours, importedRecordings, duplicates, failed);
	}

	/** Makes a plan from a ride, to ride it again. If there already is one, that is the result. */
	public long planFrom(Recording recording) {
		return storeTour(recording.name(), recording.coordinates())
			.or(() -> tours.findImported(hash(recording.coordinates(), null)))
			.orElseThrow();
	}

	private Optional<Long> storeTour(String name, List<Coordinate> line) {
		return tours.insertImported(name, line, Geo.length(line), Geo.ascent(line), hash(line, null));
	}

	private Optional<Long> storeRecording(String name, GpxTrack track, byte[] content) {
		List<Coordinate> line = track.coordinates();
		return recordings.insert(new NewRecording(name, track.startedAt(), line, track.times(), Geo.length(line),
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

	/** @param tours ids of the imported tours, likewise for recordings */
	public record ImportResult(List<Long> tours, List<Long> recordings, int duplicates, List<String> failed) {
	}
}
