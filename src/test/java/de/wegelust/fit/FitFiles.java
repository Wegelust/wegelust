package de.wegelust.fit;

import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/** Creates files like those of a device, because real ones tell where somebody lives. */
public final class FitFiles {

	private static final long EPOCH = 631_065_600;
	private static final int ACTIVITY = 4;

	private FitFiles() {
	}

	public static byte[] ride(Instant start, int secondsBetweenPoints, List<Coordinate> line) {
		return file(ACTIVITY, 7, start, secondsBetweenPoints, line);
	}

	/** @param line null for points without a position */
	static byte[] file(int type, int subSport, Instant start, int secondsBetweenPoints, List<@Nullable Coordinate> line) {
		ByteArrayOutputStream data = new ByteArrayOutputStream();
		data.writeBytes(new byte[]{0x40, 0, 0, 0, 0, 1, 0, 1, 0, 0, (byte) type});
		// with a field of another developer, two bytes long
		data.writeBytes(new byte[]{0x61, 0, 0, 20, 0, 4, (byte) 253, 4, (byte) 0x86, 0, 4, (byte) 0x85, 1, 4, (byte) 0x85,
			2, 2, (byte) 0x84, 1, 0, 2, 0});
		long time = start.getEpochSecond() - EPOCH;
		for (Coordinate point : line) {
			ByteBuffer message = ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN);
			message.put((byte) 1).putInt((int) time);
			message.putInt(point == null ? Integer.MAX_VALUE : semicircles(point.lat()));
			message.putInt(point == null ? Integer.MAX_VALUE : semicircles(point.lon()));
			message.putShort(point == null || point.elevation() == null ? (short) 0xFFFF : (short) Math.round((point.elevation() + 500) * 5));
			data.writeBytes(message.array());
			time += secondsBetweenPoints;
		}
		data.writeBytes(new byte[]{0x42, 0, 0, 18, 0, 2, 5, 1, 0, 6, 1, 0, 2, 2, (byte) subSport});
		return withHeader(data.toByteArray());
	}

	static byte[] withHeader(byte[] data) {
		return ByteBuffer.allocate(14 + data.length + 2).order(ByteOrder.LITTLE_ENDIAN)
			.put((byte) 14).put((byte) 16).putShort((short) 0).putInt(data.length)
			.put(".FIT".getBytes(StandardCharsets.US_ASCII)).putShort((short) 0).put(data).array();
	}

	static int semicircles(double degrees) {
		return (int) Math.round(degrees / 180 * (1L << 31));
	}
}
