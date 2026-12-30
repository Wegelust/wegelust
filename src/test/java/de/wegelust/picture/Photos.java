package de.wegelust.picture;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Photos for tests, with the information that cameras and komootgpx write. */
public final class Photos {

	private Photos() {
	}

	/** Red on the left, blue on the right. */
	public static byte[] plain(int width, int height, String format) {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(Color.RED);
		graphics.fillRect(0, 0, width / 2, height);
		graphics.setColor(Color.BLUE);
		graphics.fillRect(width / 2, 0, width - width / 2, height);
		graphics.dispose();
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try {
			ImageIO.write(image, format, output);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return output.toByteArray();
	}

	/** @param time like 2026:05:01 12:00:00 */
	public static byte[] jpeg(int width, int height, int orientation, String time, double lat, double lon) {
		ByteBuffer tiff = ByteBuffer.allocate(400);
		tiff.put("MM".getBytes(StandardCharsets.US_ASCII)).putShort((short) 42).putInt(8);
		// the first directory at 8, that of the camera at 60, that of the position at 100, and longer values from 200
		tiff.putShort((short) 3);
		entry(tiff, 0x0112, 3, 1, orientation << 16);
		entry(tiff, 0x8769, 4, 1, 60);
		entry(tiff, 0x8825, 4, 1, 100);
		tiff.putInt(0);
		tiff.position(60).putShort((short) 1);
		entry(tiff, 0x9003, 2, 20, 200);
		tiff.putInt(0);
		tiff.position(100).putShort((short) 4);
		entry(tiff, 1, 2, 2, 'N' << 24);
		entry(tiff, 2, 5, 3, 230);
		entry(tiff, 3, 2, 2, 'E' << 24);
		entry(tiff, 4, 5, 3, 260);
		tiff.putInt(0);
		tiff.position(200).put(time.getBytes(StandardCharsets.US_ASCII));
		degrees(tiff.position(230), lat);
		degrees(tiff.position(260), lon);
		byte[] image = plain(width, height, "jpeg");
		return ByteBuffer.allocate(image.length + 10 + tiff.capacity())
			.put(image, 0, 2)
			.putShort((short) 0xFFE1).putShort((short) (8 + tiff.capacity())).put("Exif\0\0".getBytes(StandardCharsets.US_ASCII))
			.put(tiff.array())
			.put(image, 2, image.length - 2)
			.array();
	}

	private static void entry(ByteBuffer tiff, int tag, int type, int count, int value) {
		tiff.putShort((short) tag).putShort((short) type).putInt(count).putInt(value);
	}

	private static void degrees(ByteBuffer tiff, double degrees) {
		tiff.putInt((int) Math.round(degrees * 1_000_000)).putInt(1_000_000).putInt(0).putInt(1).putInt(0).putInt(1);
	}
}
