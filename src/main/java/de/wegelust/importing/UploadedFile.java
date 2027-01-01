package de.wegelust.importing;

import de.wegelust.fit.FitActivity;
import de.wegelust.fit.FitBodyData;
import de.wegelust.gpx.Gpx;
import de.wegelust.gpx.GpxFile;
import de.wegelust.gpx.GpxBodyData;
import de.wegelust.routing.Bike;
import de.wegelust.track.Track;
import de.wegelust.track.UnreadableFileException;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * A GPX or FIT file, or a ZIP file with one of them, which is how Garmin Connect exports a ride.
 *
 * @param content without the ZIP file around it and without data about the body, which is never stored
 * @param bike    null if the file does not tell
 */
record UploadedFile(GpxFile gpx, byte[] content, boolean fit, @Nullable Bike bike) {

	/** A small ZIP file could otherwise fill the memory. */
	private static final int MAX_UNPACKED_BYTES = 50 * 1024 * 1024;

	static UploadedFile read(byte[] upload) {
		byte[] content = isZip(upload) ? unpack(upload) : upload;
		if (!FitActivity.isFit(content)) {
			return new UploadedFile(Gpx.read(new ByteArrayInputStream(content)), GpxBodyData.remove(content), false, null);
		}
		try {
			FitActivity activity = FitActivity.read(content);
			List<Track> tracks = activity.track().coordinates().size() > 1 ? List.of(activity.track()) : List.of();
			return new UploadedFile(new GpxFile(tracks, List.of(), null), FitBodyData.remove(content), true, bike(activity.kind()));
		} catch (IllegalArgumentException e) {
			throw new UnreadableFileException("Not a readable FIT file", e);
		}
	}

	private static @Nullable Bike bike(FitActivity.@Nullable Kind kind) {
		return switch (kind) {
			case GRAVEL -> Bike.GRAVEL;
			case MOUNTAIN -> Bike.MTB;
			case null -> null;
		};
	}

	private static boolean isZip(byte[] content) {
		return content.length > 4 && content[0] == 'P' && content[1] == 'K' && content[2] == 3 && content[3] == 4;
	}

	private static byte[] unpack(byte[] upload) {
		byte[] content = null;
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(upload))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				String name = entry.getName().toLowerCase(Locale.ROOT);
				// macOS adds files with the same name
				if (name.startsWith("__macosx/") || !(name.endsWith(".fit") || name.endsWith(".gpx"))) {
					continue;
				}
				if (content != null) {
					throw new UnreadableFileException("More than one file in the ZIP file");
				}
				content = zip.readNBytes(MAX_UNPACKED_BYTES + 1);
				if (content.length > MAX_UNPACKED_BYTES) {
					throw new UnreadableFileException("The file in the ZIP file is too large");
				}
			}
		} catch (IOException | IllegalArgumentException e) {
			throw new UnreadableFileException("Not a readable ZIP file", e);
		}
		if (content == null) {
			throw new UnreadableFileException("No ride in the ZIP file");
		}
		return content;
	}
}
