package de.wegelust.picture;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.lang.GeoLocation;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.MetadataException;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * An uploaded photo in the sizes that are shown. They are drawn anew, so nothing of the original file is left in them,
 * such as the position or the number of the camera.
 *
 * @param position null if the file does not tell
 * @param takenAt  null if the file does not tell
 */
record PhotoFile(byte[] content, byte[] thumbnail, int width, int height, @Nullable String title, @Nullable Coordinate position,
				 @Nullable Instant takenAt) {

	private static final int MAX_SIDE = 1600;
	private static final int THUMBNAIL_SIDE = 320;
	/** A small file could otherwise fill the memory. */
	private static final long MAX_PIXELS = 100_000_000;
	private static final Set<String> FORMATS = Set.of("jpeg", "png");
	private static final int MAX_TITLE = 200;

	/** @param timeZone of cameras that do not write one */
	static PhotoFile read(byte[] file, ZoneId timeZone) {
		// without a directory for temporary files
		ImageIO.setUseCache(false);
		try {
			BufferedImage image = decode(file);
			Metadata metadata = metadata(file);
			BufferedImage picture = draw(image, MAX_SIDE, orientation(metadata));
			return new PhotoFile(encode(picture, 0.82f), encode(draw(picture, THUMBNAIL_SIDE, 1), 0.75f), picture.getWidth(),
				picture.getHeight(), title(metadata), position(metadata), takenAt(metadata, timeZone));
		} catch (IOException | IllegalArgumentException | IndexOutOfBoundsException e) {
			throw new PictureException("Not a readable picture", e);
		}
	}

	/** Reads only every second pixel, or even less, if that is still enough. */
	private static BufferedImage decode(byte[] file) throws IOException {
		try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(file))) {
			Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
			if (!readers.hasNext()) {
				throw new PictureException("Unknown format");
			}
			ImageReader reader = readers.next();
			try {
				if (!FORMATS.contains(reader.getFormatName().toLowerCase(Locale.ROOT))) {
					throw new PictureException("Unknown format");
				}
				reader.setInput(input, true, true);
				long width = reader.getWidth(0);
				long height = reader.getHeight(0);
				if (width * height > MAX_PIXELS) {
					throw new PictureException("Too large");
				}
				int step = (int) Math.max(1, Math.max(width, height) / (2 * MAX_SIDE));
				ImageReadParam param = reader.getDefaultReadParam();
				param.setSourceSubsampling(step, step, 0, 0);
				return reader.read(0, param);
			} finally {
				reader.dispose();
			}
		}
	}

	/** @param orientation how the camera was held, from 1 to 8 as in EXIF */
	private static BufferedImage draw(BufferedImage image, int maxSide, int orientation) {
		int width = image.getWidth();
		int height = image.getHeight();
		double scale = Math.min(1, (double) maxSide / Math.max(width, height));
		int scaledWidth = Math.max(1, (int) Math.round(width * scale));
		int scaledHeight = Math.max(1, (int) Math.round(height * scale));
		boolean turned = orientation >= 5;
		BufferedImage result = new BufferedImage(turned ? scaledHeight : scaledWidth, turned ? scaledWidth : scaledHeight,
			BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = result.createGraphics();
		try {
			graphics.setColor(Color.WHITE);
			graphics.fillRect(0, 0, result.getWidth(), result.getHeight());
			graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			graphics.transform(upright(orientation, scaledWidth, scaledHeight));
			// in steps, because each pixel only considers its neighbors
			BufferedImage source = image;
			while (source.getWidth() > 2 * scaledWidth && source.getHeight() > 2 * scaledHeight) {
				source = half(source);
			}
			graphics.drawImage(source, 0, 0, scaledWidth, scaledHeight, null);
		} finally {
			graphics.dispose();
		}
		return result;
	}

	private static BufferedImage half(BufferedImage image) {
		BufferedImage result = new BufferedImage(image.getWidth() / 2, image.getHeight() / 2, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = result.createGraphics();
		try {
			graphics.setColor(Color.WHITE);
			graphics.fillRect(0, 0, result.getWidth(), result.getHeight());
			graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			graphics.drawImage(image, 0, 0, result.getWidth(), result.getHeight(), null);
		} finally {
			graphics.dispose();
		}
		return result;
	}

	private static AffineTransform upright(int orientation, int width, int height) {
		return switch (orientation) {
			case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
			case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
			case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
			case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
			case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
			case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
			case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
			default -> new AffineTransform();
		};
	}

	private static byte[] encode(BufferedImage image, float quality) throws IOException {
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (ImageOutputStream stream = ImageIO.createImageOutputStream(output)) {
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(quality);
			writer.setOutput(stream);
			writer.write(null, new IIOImage(image, null, null), param);
		} finally {
			writer.dispose();
		}
		return output.toByteArray();
	}

	/** A picture without readable information is still a picture. */
	private static Metadata metadata(byte[] file) {
		try {
			return ImageMetadataReader.readMetadata(new ByteArrayInputStream(file));
		} catch (ImageProcessingException | IOException e) {
			return new Metadata();
		}
	}

	private static int orientation(Metadata metadata) {
		Directory directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
		try {
			return directory != null && directory.containsTag(ExifIFD0Directory.TAG_ORIENTATION)
				? directory.getInt(ExifIFD0Directory.TAG_ORIENTATION) : 1;
		} catch (MetadataException e) {
			return 1;
		}
	}

	private static @Nullable String title(Metadata metadata) {
		Directory directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
		// a zero can not be stored
		String title = directory == null ? null : directory.getString(ExifIFD0Directory.TAG_IMAGE_DESCRIPTION, "UTF-8");
		title = title == null ? "" : title.replaceAll("\\p{Cntrl}", " ").strip();
		return title.isEmpty() ? null : title.substring(0, title.offsetByCodePoints(0, Math.min(MAX_TITLE, title.codePointCount(0, title.length()))));
	}

	private static @Nullable Coordinate position(Metadata metadata) {
		GpsDirectory directory = metadata.getFirstDirectoryOfType(GpsDirectory.class);
		GeoLocation location = directory == null ? null : directory.getGeoLocation();
		// cameras write zeros as long as they do not know the position
		return location == null || location.isZero() || !Coordinate.isValid(location.getLongitude(), location.getLatitude()) ? null
			: new Coordinate(location.getLongitude(), location.getLatitude());
	}

	private static @Nullable Instant takenAt(Metadata metadata, ZoneId timeZone) {
		ExifSubIFDDirectory directory = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
		Date date = directory == null ? null : directory.getDateOriginal(TimeZone.getTimeZone(timeZone));
		return date == null ? null : date.toInstant();
	}
}
