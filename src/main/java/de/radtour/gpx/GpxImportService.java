package de.radtour.gpx;

import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
import de.radtour.recording.RecordingRepository;
import de.radtour.tour.TourRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

@Service
public class GpxImportService {

	private final TourRepository tours;
	private final RecordingRepository recordings;

	GpxImportService(TourRepository tours, RecordingRepository recordings) {
		this.tours = tours;
		this.recordings = recordings;
	}

	/** One unreadable file does not prevent the import of the others. */
	public ImportResult importFiles(List<MultipartFile> files, ImportType type) {
		int imported = 0;
		int duplicates = 0;
		List<String> failed = new ArrayList<>();
		for (MultipartFile file : files) {
			String fileName = file.getOriginalFilename() == null ? "GPX" : file.getOriginalFilename();
			List<GpxTrack> tracks;
			try (InputStream input = file.getInputStream()) {
				tracks = Gpx.read(input);
			} catch (IOException | GpxException e) {
				tracks = List.of();
			}
			if (tracks.isEmpty()) {
				failed.add(fileName);
			}
			for (GpxTrack track : tracks) {
				if (store(track, fileName, type)) {
					imported++;
				} else {
					duplicates++;
				}
			}
		}
		return new ImportResult(imported, duplicates, failed);
	}

	private boolean store(GpxTrack track, String fileName, ImportType type) {
		String name = track.name() == null || track.name().isBlank()
			? fileName.replaceFirst("(?i)\\.gpx$", "")
			: track.name();
		List<Coordinate> line = track.coordinates();
		double distance = Geo.length(line);
		double ascent = Geo.ascent(line);
		return switch (type) {
			case PLANNED -> tours.insertImported(name, line, distance, ascent, hash(track, false));
			// the same way ridden on two days is not a duplicate
			case RIDDEN -> recordings.insert(name, track.startedAt(), line, distance, ascent, hash(track, true));
		};
	}

	private static String hash(GpxTrack track, boolean withTime) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			if (withTime) {
				digest.update(String.valueOf(track.startedAt()).getBytes(StandardCharsets.UTF_8));
			}
			for (Coordinate point : track.coordinates()) {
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

	public record ImportResult(int imported, int duplicates, List<String> failed) {
	}
}
