package de.wegelust.fit;

import de.wegelust.geo.Coordinate;
import de.wegelust.track.Track;
import org.jspecify.annotations.Nullable;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a ride from a FIT file, the format in which Garmin and other devices record.
 *
 * @param track  without a name, the files do not contain any. Points without a position are left out.
 * @param kind  null if the device was set to something else
 */
public record FitActivity(Track track, @Nullable Kind kind) {

	/** The kinds of rides that a device tells apart from those on a road. */
	public enum Kind {
		GRAVEL, MOUNTAIN
	}

	/** FIT counts the seconds since 1989-12-31T00:00:00Z. */
	private static final long EPOCH = 631_065_600;
	private static final int MIN_HEADER_SIZE = 12;

	private static final int FILE_ID = 0;
	private static final int SESSION = 18;
	private static final int RECORD = 20;
	private static final int TIMESTAMP = 253;

	private static final int ACTIVITY_FILE = 4;
	private static final int MOUNTAIN = 8;
	private static final int DOWNHILL = 9;
	private static final int GRAVEL_CYCLING = 46;
	private static final int E_BIKE_MOUNTAIN = 47;
	private static final int UNKNOWN_POSITION = 0x7FFFFFFF;
	private static final long UNKNOWN_UINT32 = 0xFFFFFFFFL;
	private static final int UNKNOWN_UINT16 = 0xFFFF;

	public static boolean isFit(byte[] content) {
		return content.length >= MIN_HEADER_SIZE && new String(content, 8, 4, StandardCharsets.US_ASCII).equals(".FIT");
	}

	/** @throws IllegalArgumentException if the file is damaged or not a recorded activity */
	public static FitActivity read(byte[] content) {
		if (!isFit(content)) {
			throw new IllegalArgumentException("Not a FIT file");
		}
		try {
			return new Reader(content).read();
		} catch (BufferUnderflowException e) {
			throw new IllegalArgumentException("The FIT file is damaged", e);
		}
	}

	private record Field(int number, int size) {
	}

	/** @param skippedBytes fields of other developers, after the usual ones */
	private record Definition(int message, ByteOrder order, List<Field> fields, int skippedBytes) {
	}

	private static final class Reader {

		private final ByteBuffer data;
		/** A message refers to its definition with a number from 0 to 15, which can be defined again. */
		private final @Nullable Definition[] definitions = new Definition[16];
		private final List<Coordinate> coordinates = new ArrayList<>();
		private final List<@Nullable Instant> times = new ArrayList<>();
		private long lastTimestamp;
		private boolean activity;
		private @Nullable Kind kind;

		private Reader(byte[] content) {
			int headerSize = Byte.toUnsignedInt(content[0]);
			long dataSize = Integer.toUnsignedLong(ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
			if (headerSize < MIN_HEADER_SIZE || headerSize + dataSize > content.length) {
				throw new IllegalArgumentException("The FIT file is incomplete");
			}
			this.data = ByteBuffer.wrap(content, headerSize, (int) dataSize);
		}

		private FitActivity read() {
			while (data.hasRemaining()) {
				int header = nextByte();
				if ((header & 0x80) != 0) {
					// two bits for the definition, and five for the seconds since the last timestamp
					lastTimestamp += (header - lastTimestamp) & 0x1F;
					readMessage(header >> 5 & 0x03);
				} else if ((header & 0x40) != 0) {
					definitions[header & 0x0F] = readDefinition((header & 0x20) != 0);
				} else {
					readMessage(header & 0x0F);
				}
			}
			if (!activity) {
				throw new IllegalArgumentException("Not a recorded activity");
			}
			return new FitActivity(new Track(null, coordinates, times), kind);
		}

		private Definition readDefinition(boolean withDeveloperFields) {
			nextByte();
			ByteOrder order = nextByte() == 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
			int message = Short.toUnsignedInt(data.order(order).getShort());
			List<Field> fields = new ArrayList<>();
			for (int i = nextByte(); i > 0; i--) {
				fields.add(new Field(nextByte(), nextByte()));
				nextByte();
			}
			int skippedBytes = 0;
			if (withDeveloperFields) {
				for (int i = nextByte(); i > 0; i--) {
					nextByte();
					skippedBytes += nextByte();
					nextByte();
				}
			}
			return new Definition(message, order, List.copyOf(fields), skippedBytes);
		}

		private void readMessage(int number) {
			Definition definition = definitions[number];
			if (definition == null) {
				throw new IllegalArgumentException("A message without definition");
			}
			data.order(definition.order);
			int lat = UNKNOWN_POSITION;
			int lon = UNKNOWN_POSITION;
			Double elevation = null;
			for (Field field : definition.fields) {
				if (data.remaining() < field.size) {
					throw new BufferUnderflowException();
				}
				int position = data.position();
				if (field.number == TIMESTAMP && field.size == 4) {
					long timestamp = Integer.toUnsignedLong(data.getInt(position));
					if (timestamp != UNKNOWN_UINT32) {
						lastTimestamp = timestamp;
					}
				} else if (definition.message == RECORD) {
					if (field.number == 0 && field.size == 4) {
						lat = data.getInt(position);
					} else if (field.number == 1 && field.size == 4) {
						lon = data.getInt(position);
					} else if (field.number == 2 && field.size == 2 && elevation == null) {
						int value = Short.toUnsignedInt(data.getShort(position));
						elevation = value == UNKNOWN_UINT16 ? null : toElevation(value);
					} else if (field.number == 78 && field.size == 4) {
						long value = Integer.toUnsignedLong(data.getInt(position));
						elevation = value == UNKNOWN_UINT32 ? elevation : toElevation(value);
					}
				} else if (definition.message == FILE_ID && field.number == 0 && field.size == 1) {
					activity = data.get(position) == ACTIVITY_FILE;
				} else if (definition.message == SESSION && field.number == 6 && field.size == 1) {
					kind = switch (data.get(position)) {
						case GRAVEL_CYCLING -> Kind.GRAVEL;
						case MOUNTAIN, DOWNHILL, E_BIKE_MOUNTAIN -> Kind.MOUNTAIN;
						default -> kind;
					};
				}
				data.position(position + field.size);
			}
			if (data.remaining() < definition.skippedBytes) {
				throw new BufferUnderflowException();
			}
			data.position(data.position() + definition.skippedBytes);
			if (definition.message == RECORD && lat != UNKNOWN_POSITION && lon != UNKNOWN_POSITION) {
				addPoint(toDegrees(lon), toDegrees(lat), elevation);
			}
		}

		private void addPoint(double lon, double lat, @Nullable Double elevation) {
			if (!Coordinate.isValid(lon, lat)) {
				throw new IllegalArgumentException("Coordinate out of range");
			}
			coordinates.add(new Coordinate(lon, lat, elevation));
			times.add(lastTimestamp == 0 ? null : Instant.ofEpochSecond(EPOCH + lastTimestamp));
		}

		private static double toElevation(long value) {
			return value / 5.0 - 500;
		}

		/** Rounded to about 1 cm, the device does not know it any better. */
		private static double toDegrees(int semicircles) {
			return Math.round(semicircles * 180.0 / (1L << 31) * 1e7) / 1e7;
		}

		private int nextByte() {
			return Byte.toUnsignedInt(data.get());
		}
	}
}
