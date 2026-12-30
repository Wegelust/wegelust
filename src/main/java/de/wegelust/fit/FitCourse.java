package de.wegelust.fit;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.track.TrackPlace;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Writes a route as a FIT course, the format in which Garmin devices keep their routes.
 * It has the same messages as the courses of Garmin Connect.
 */
public final class FitCourse {

	/** FIT counts the seconds since 1989-12-31T00:00:00Z. */
	private static final long EPOCH = 631_065_600;
	private static final int HEADER_SIZE = 14;
	private static final int COURSE_FILE = 6;
	private static final int CYCLING = 2;
	/** Including the zero at its end. */
	private static final int NAME_SIZE = 50;
	private static final long UNKNOWN_ALTITUDE = 0xFFFF;
	/** Places that are closer are treated as if they were on the route. */
	private static final int ON_ROUTE_METERS = 30;

	private static final int GENERIC = 0;
	private static final int WATER = 3;
	private static final int FOOD = 4;

	private static final int[] CRC_TABLE = {
		0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
		0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400
	};

	/** The base types of the FIT protocol, with their size in bytes. */
	private enum Type {
		ENUM(0x00, 1), STRING(0x07, NAME_SIZE), UINT16(0x84, 2), SINT32(0x85, 4), UINT32(0x86, 4), UINT32Z(0x8C, 4);

		private final int code;
		private final int size;

		Type(int code, int size) {
			this.code = code;
			this.size = size;
		}
	}

	private record Field(int number, Type type) {
	}

	/** The position in the enum is the local number of the message. */
	private enum Message {
		FILE_ID(0, new Field(3, Type.UINT32Z), new Field(4, Type.UINT32), new Field(1, Type.UINT16),
			new Field(2, Type.UINT16), new Field(0, Type.ENUM)),
		COURSE(31, new Field(4, Type.ENUM), new Field(5, Type.STRING)),
		LAP(19, new Field(253, Type.UINT32), new Field(2, Type.UINT32), new Field(3, Type.SINT32), new Field(4, Type.SINT32),
			new Field(5, Type.SINT32), new Field(6, Type.SINT32), new Field(7, Type.UINT32), new Field(8, Type.UINT32),
			new Field(9, Type.UINT32), new Field(21, Type.UINT16), new Field(22, Type.UINT16), new Field(25, Type.ENUM)),
		EVENT(21, new Field(253, Type.UINT32), new Field(0, Type.ENUM), new Field(1, Type.ENUM), new Field(4, Type.ENUM)),
		RECORD(20, new Field(253, Type.UINT32), new Field(0, Type.SINT32), new Field(1, Type.SINT32),
			new Field(5, Type.UINT32), new Field(2, Type.UINT16)),
		COURSE_POINT(32, new Field(254, Type.UINT16), new Field(1, Type.UINT32), new Field(2, Type.SINT32),
			new Field(3, Type.SINT32), new Field(4, Type.UINT32), new Field(5, Type.ENUM), new Field(6, Type.STRING));

		private final int number;
		private final Field[] fields;

		Message(int number, Field... fields) {
			this.number = number;
			this.fields = fields;
		}
	}

	/** A place together with the position on the route that is closest to it. */
	private record Stop(TrackPlace place, Geo.Projection projection) {
	}

	private final ByteArrayOutputStream data = new ByteArrayOutputStream();

	private FitCourse() {
	}

	/**
	 * Courses need a time for every point, which comes from the speed.
	 *
	 * @param places devices expect them on the route, so they are moved there and their name tells how far away they are
	 * @param speed  average in km/h, for the times
	 */
	public static byte[] write(String name, List<Coordinate> line, List<TrackPlace> places, double speed, Instant createdAt) {
		if (line.size() < 2) {
			throw new IllegalArgumentException("A course needs at least two points");
		}
		double metersPerSecond = speed / 3.6;
		double[] distances = Geo.cumulativeDistances(line);
		double length = distances[distances.length - 1];
		long start = createdAt.getEpochSecond() - EPOCH;
		long duration = Math.round(length / metersPerSecond);
		Coordinate first = line.getFirst();
		Coordinate last = line.getLast();

		FitCourse course = new FitCourse();
		course.define(Message.FILE_ID);
		// manufacturer and product are those of Garmin Connect
		course.add(Message.FILE_ID, 1, start, 1, 65534, COURSE_FILE);
		course.define(Message.COURSE);
		course.add(Message.COURSE, shorten(name, NAME_SIZE - 1), CYCLING);
		course.define(Message.LAP);
		course.add(Message.LAP, start, start, semicircles(first.lat()), semicircles(first.lon()), semicircles(last.lat()),
			semicircles(last.lon()), duration * 1000, duration * 1000, Math.round(length * 100),
			Math.round(Geo.ascent(line)), Math.round(Geo.ascent(line.reversed())), CYCLING);
		course.define(Message.EVENT);
		// the timer starts, and stops at the end
		course.add(Message.EVENT, start, 0, 0, 0);
		course.addPlaces(places, line, distances, start, metersPerSecond);
		course.define(Message.RECORD);
		for (int i = 0; i < distances.length; i++) {
			Coordinate point = line.get(i);
			course.add(Message.RECORD, start + Math.round(distances[i] / metersPerSecond), semicircles(point.lat()),
				semicircles(point.lon()), Math.round(distances[i] * 100), altitude(point));
		}
		course.add(Message.EVENT, start + duration, 0, 4, 0);
		return course.toFile();
	}

	private void addPlaces(List<TrackPlace> places, List<Coordinate> line, double[] distances, long start, double metersPerSecond) {
		if (places.isEmpty()) {
			return;
		}
		List<Stop> stops = places.stream().map(place -> new Stop(place, Geo.project(place.position(), line, distances)))
			.sorted(Comparator.comparingDouble(stop -> stop.projection().along())).toList();
		define(Message.COURSE_POINT);
		for (int i = 0; i < stops.size(); i++) {
			Stop stop = stops.get(i);
			double along = stop.projection().along();
			Coordinate position = positionAt(along, line, distances);
			add(Message.COURSE_POINT, nameOf(stop), i, start + Math.round(along / metersPerSecond), semicircles(position.lat()),
				semicircles(position.lon()), Math.round(along * 100), typeOf(stop.place()));
		}
	}

	private static Coordinate positionAt(double along, List<Coordinate> line, double[] distances) {
		int next = 1;
		while (next < distances.length - 1 && distances[next] < along) {
			next++;
		}
		Coordinate from = line.get(next - 1);
		Coordinate to = line.get(next);
		double length = distances[next] - distances[next - 1];
		double fraction = length == 0 ? 0 : Math.clamp((along - distances[next - 1]) / length, 0, 1);
		return new Coordinate(from.lon() + fraction * (to.lon() - from.lon()), from.lat() + fraction * (to.lat() - from.lat()));
	}

	/** Shortens the name of the place, but never the distance. */
	private static byte[] nameOf(Stop stop) {
		double meters = stop.projection().distance();
		String away = meters < ON_ROUTE_METERS ? ""
			: meters < 995 ? ", %d m abseits".formatted(Math.round(meters / 10) * 10)
			: String.format(Locale.GERMAN, ", %.1f km abseits", meters / 1000);
		byte[] name = shorten(Objects.requireNonNullElse(stop.place().name(), "POI"), NAME_SIZE - 1 - away.length());
		return ByteBuffer.allocate(name.length + away.length()).put(name).put(away.getBytes(StandardCharsets.UTF_8)).array();
	}

	/** Only types that old devices know as well. */
	private static int typeOf(TrackPlace place) {
		return switch (Objects.requireNonNullElse(place.symbol(), "")) {
			case "Drinking Water" -> WATER;
			// at a gas station cyclists get something to eat
			case "Shopping Center", "Restaurant", "Gas Station" -> FOOD;
			default -> GENERIC;
		};
	}

	private static long semicircles(double degrees) {
		// 180 degrees would be one more than the largest number
		return Math.min(Integer.MAX_VALUE, Math.round(degrees * (1L << 31) / 180));
	}

	private static long altitude(Coordinate point) {
		return point.elevation() == null ? UNKNOWN_ALTITUDE : Math.clamp(Math.round((point.elevation() + 500) * 5), 0, UNKNOWN_ALTITUDE - 1);
	}

	private void define(Message message) {
		ByteBuffer buffer = buffer(6 + 3 * message.fields.length);
		// the second zero stands for little endian
		buffer.put((byte) (0x40 | message.ordinal())).put((byte) 0).put((byte) 0);
		buffer.putShort((short) message.number).put((byte) message.fields.length);
		for (Field field : message.fields) {
			buffer.put((byte) field.number).put((byte) field.type.size).put((byte) field.type.code);
		}
		data.writeBytes(buffer.array());
	}

	/** The values have the order of the fields. */
	private void add(Message message, long... values) {
		data.write(message.ordinal());
		for (int i = 0; i < values.length; i++) {
			int size = message.fields[i].type.size;
			data.write(buffer(Long.BYTES).putLong(values[i]).array(), 0, size);
		}
	}

	/** For messages whose last field is a text. */
	private void add(Message message, byte[] text, long... values) {
		add(message, values);
		data.writeBytes(ByteBuffer.allocate(NAME_SIZE).put(text).array());
	}

	/** Does not cut a character into pieces. */
	private static byte[] shorten(String name, int maxSize) {
		StringBuilder result = new StringBuilder();
		int size = 0;
		for (int character : name.codePoints().toArray()) {
			String text = Character.toString(character);
			size += text.getBytes(StandardCharsets.UTF_8).length;
			if (size > maxSize) {
				break;
			}
			result.append(text);
		}
		return result.toString().getBytes(StandardCharsets.UTF_8);
	}

	private byte[] toFile() {
		ByteBuffer file = buffer(HEADER_SIZE + data.size() + 2);
		file.put((byte) HEADER_SIZE).put((byte) 0x10).putShort((short) 2132).putInt(data.size());
		file.put(".FIT".getBytes(StandardCharsets.US_ASCII));
		file.putShort((short) crc(file.array(), 0, 12));
		file.put(data.toByteArray());
		file.putShort((short) crc(file.array(), HEADER_SIZE, data.size()));
		return file.array();
	}

	private static ByteBuffer buffer(int size) {
		return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
	}

	static int crc(byte[] bytes, int offset, int length) {
		int crc = 0;
		for (int i = offset; i < offset + length; i++) {
			crc = (crc >> 4) ^ CRC_TABLE[crc & 15] ^ CRC_TABLE[bytes[i] & 15];
			crc = (crc >> 4) ^ CRC_TABLE[crc & 15] ^ CRC_TABLE[(bytes[i] >> 4) & 15];
		}
		return crc;
	}
}
