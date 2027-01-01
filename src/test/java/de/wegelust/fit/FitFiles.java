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
		data.writeBytes(new byte[]{0x43, 0, 0, (byte) 206, 0, 4, 0, 1, 2, 1, 1, 2, 2, 1, 2, 3, 5, 7, 3, 0, 0, (byte) 0x84, 'g', 'e', 'a', 'r', 0});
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

	/**
	 * A ride with data about the body: in the points, in the summary, in the profile of the user, in an event, in a message that is
	 * not documented, and in a field of an app on the device.
	 *
	 * @param value of all these fields, 255 stands for unknown
	 */
	public static byte[] withBodyData(int value) {
		ByteArrayOutputStream data = new ByteArrayOutputStream();
		byte body = (byte) value;
		data.writeBytes(new byte[]{0x40, 0, 0, 0, 0, 1, 0, 1, 0, 0, (byte) ACTIVITY});
		// two fields of developer 0, the first one is the heart rate
		data.writeBytes(new byte[]{0x43, 0, 0, (byte) 206, 0, 4, 0, 1, 2, 1, 1, 2, 2, 1, 2, 3, 6, 7});
		data.writeBytes(new byte[]{3, 0, 0, 2, 'm', 'y', '_', 'h', 'r', 0, 3, 0, 1, 2, 'c', 'h', 'r', 'o', 'm', 0});
		// time, position, heart rate, cadence
		data.writeBytes(new byte[]{0x61, 0, 0, 20, 0, 5, (byte) 253, 4, (byte) 0x86, 0, 4, (byte) 0x85, 1, 4, (byte) 0x85, 3, 1, 2, 4, 1, 2,
			2, 0, 1, 0, 1, 1, 0});
		for (int i = 0; i < 2; i++) {
			data.writeBytes(ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN).put((byte) 1).putInt(1_000_000_000 + i)
				.putInt(semicircles(49 + i * 0.01)).putInt(semicircles(8)).put(body).put((byte) 85).put(body).put((byte) 77).array());
		}
		// average of the heart rate, calories, a field that is not documented, and the average of the cadence
		data.writeBytes(new byte[]{0x42, 0, 0, 18, 0, 4, 16, 1, 2, 11, 2, (byte) 0x84, (byte) 205, 1, 2, 18, 1, 2, 2, body, body, body, body, 85});
		// weight, age and the setting of the language
		data.writeBytes(new byte[]{0x44, 0, 0, 3, 0, 3, 4, 2, (byte) 0x84, 2, 1, 2, 5, 1, 0, 4, body, body, body, 1});
		// the data comes before the kind of the event: heart rate after the ride, and a gear
		data.writeBytes(new byte[]{0x45, 0, 0, 21, 0, 2, 3, 4, (byte) 0x86, 0, 1, 0, 5, body, body, body, body, 21, 5, 1, 2, 3, 4, 42});
		// message 140 is not documented, its time stays
		data.writeBytes(new byte[]{0x46, 0, 0, (byte) 140, 0, 2, (byte) 253, 4, (byte) 0x86, 1, 1, 2, 6, 1, 2, 3, 4, body});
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
