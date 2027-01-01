package de.wegelust.fit;

import org.jspecify.annotations.Nullable;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Removes what a FIT file tells about the body of the rider, such as the heart rate, the weight or the calories. These values are
 * replaced with those that stand for "unknown", everything else stays where it is. What Garmin has not documented is removed as
 * well, because nobody else knows what it contains.
 */
public final class FitBodyData {

	private static final int RECORD = 20;
	private static final int EVENT = 21;
	private static final int FIELD_DESCRIPTION = 206;
	private static final int TIMESTAMP = 253;

	/**
	 * The fields that stay, for each message. These are all in the profile of Garmin's FIT SDK, version 21.225, except for those
	 * about the body.
	 */
	private static final Map<Integer, BitSet> ALLOWED = parse("""
		0: 0-5 8
		1: 0-1 21 23
		2: 0-2 4-5 12 36 39-40 46-47 55-59 80 86 89-90 94-95 134 174
		3: 0 5-7 13-14 16 18 21-23 30 47 49 254
		4: 0-1 3 254
		5: 0-5 7 254
		6: 0-24 37-41 44 254
		7: 3 7
		9: 1-2 254
		12: 0-1 3
		18: 0-10 14-15 18-23 25-39 41-63 66-71 78-80 82-94 101-108 110-134 139-142 150 156 159-161 181-183 186-187 199-200 211 254
		19: 0-10 13-14 17-30 32-35 37-56 58-62 70-71 73-83 90-124 127-129 149-151 153-154 156-157 161 254
		20: 0-2 4-13 17-19 28-32 39-53 62 67-73 78 81-85 87 91-96 102 114-115 117-120 123 127 129
		21: 0-4 7-15 21-24
		23: 0-7 10-11 18-22 25 27 32
		26: 4-6 8 11 14-15 17 254
		27: 0-13 19-22 254
		28: 0-6
		31: 4-7
		32: 1-6 8 254
		33: 0-1 3-6 9 254
		34: 0-6
		35: 3 5 254
		37: 0-4 254
		38: 0-3 254
		39: 0-3 254
		49: 0-1
		53: 0-1 254
		72: 0-4
		80: 0-4
		81: 0-4
		82: 0-4
		101: 0-7 9-10 12 18-21 254
		104: 2
		106: 0-1
		127: 0-12
		128: 0-14
		129: 0-4
		131: 0-1 254
		142: 0-10 13-14 17-48 50-54 56-87 89-93 254
		145: 0-4 250
		148: 0-8
		149: 0-5 254
		150: 1-6 254
		151: 1 3-4 7-11 254
		158: 0-5 254
		159: 0-1 254
		160: 0-7
		161: 0-3
		162: 0-5
		164: 0-7
		165: 0-10
		167: 0-5
		169: 0-1
		174: 0-7
		177: 0-1
		178: 0-10
		184: 0-2
		185: 0-1 254
		186: 0-1 254
		187: 0-4 6-7
		200: 0-3
		201: 0-5
		202: 0-6 8-11
		206: 0-10 13-15
		207: 0-4
		208: 0-7
		209: 0-3
		210: 0-4
		216: 0-1 3-5 7-9 14-15
		225: 0 3-11 254
		258: 0-18 21-27 29-30 35-37 254
		259: 0-3 254
		262: 0-11 254
		264: 0-2 254
		268: 0-4 10-11 15-17 22-25
		285: 0-8
		289: 0-4
		312: 0-4 9 11-14 17-27 29-59 62-74 78 80-81 88-90 93 99 104 110 112-122 127 142 144 169-173 254
		313: 0-9 12 14-44 47-56 58-60 65-69 71 77 79 91 101 105-107 254
		317: 0-5
		319: 0-1
		323: 0-3
		364: 0 21-23
		365: 0-16
		366: 0-5
		375: 0-3
		387: 0-6
		388: 0-1
		393: 0-11 254
		""");

	/** What the data of an event means depends on its kind. Missing are alerts for the heart rate and calories, and the recovery. */
	private static final BitSet ALLOWED_EVENTS = parseNumbers("0 3-12 15-20 22-24 26-28 32-33 36 42-47 54 56-57 71-73 75-76 81-82");

	/** Apps on the device add fields of their own, only the name tells what they are. */
	private static final Pattern BODY = Pattern.compile("heart|puls|bpm|calor|kcal|weight|respir|breath|oxygen|h(a)?emoglobin|stress|body|skin|"
		+ "core|glucose|lactate|sweat|hydration|fatigue|recovery|(?<![a-z])(hr|hrv|hrr|rr|rmssd|vo2(max)?|spo2|smo2|thb|o2hb|hhb|age|rpe|epoc|trimp)(?![a-z])",
		Pattern.CASE_INSENSITIVE);

	private static final int SINT8 = 0x01;
	private static final int STRING = 0x07;
	private static final int UINT8Z = 0x0A;
	private static final int BYTE = 0x0D;
	private static final int SINT16 = 0x83;
	private static final int SINT32 = 0x85;
	private static final int UINT16Z = 0x8B;
	private static final int UINT32Z = 0x8C;
	private static final int SINT64 = 0x8E;
	private static final int UINT64Z = 0x90;

	/** @param developer index of the developer, null for the usual fields */
	private record Field(int number, int size, int type, @Nullable Integer developer) {
	}

	private record Definition(int message, ByteOrder order, List<Field> fields) {
	}

	private record DeveloperField(int developer, int number) {
	}

	private final byte[] content;
	private final ByteBuffer data;
	private final @Nullable Definition[] definitions = new Definition[16];
	/** Those that have a description which does not sound like the body. */
	private final Set<DeveloperField> developerFields = new HashSet<>();

	/** Each line is a message with its fields. */
	private static Map<Integer, BitSet> parse(String lines) {
		Map<Integer, BitSet> fields = new HashMap<>();
		lines.lines().forEach(line -> {
			String[] parts = line.split(": ");
			fields.put(Integer.valueOf(parts[0]), parseNumbers(parts[1]));
		});
		return Map.copyOf(fields);
	}

	/** Such as "1-3 7". */
	private static BitSet parseNumbers(String text) {
		BitSet numbers = new BitSet();
		for (String range : text.split(" ")) {
			String[] ends = range.split("-");
			numbers.set(Integer.parseInt(ends[0]), Integer.parseInt(ends[ends.length - 1]) + 1);
		}
		return numbers;
	}

	private FitBodyData(byte[] content, int start, int end) {
		this.content = content;
		this.data = ByteBuffer.wrap(content, 0, end).position(start);
	}

	/**
	 * @return the same array if there is nothing to remove
	 * @throws IllegalArgumentException if the file is damaged
	 */
	public static byte[] remove(byte[] file) {
		byte[] result = file.clone();
		int start = 0;
		// several files may follow each other
		while (start == 0 || FitActivity.isFit(Arrays.copyOfRange(result, start, Math.min(result.length, start + 14)))) {
			int headerSize = Byte.toUnsignedInt(result[start]);
			long dataSize = Integer.toUnsignedLong(ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).getInt(start + 4));
			if (headerSize < 12 || start + headerSize + dataSize > result.length) {
				throw new IllegalArgumentException("The FIT file is incomplete");
			}
			int dataStart = start + headerSize;
			int end = dataStart + (int) dataSize;
			try {
				new FitBodyData(result, dataStart, end).clear();
			} catch (BufferUnderflowException e) {
				throw new IllegalArgumentException("The FIT file is damaged", e);
			}
			if (end + 2 > result.length) {
				break;
			}
			if (!Arrays.equals(file, dataStart, end, result, dataStart, end)) {
				ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putShort(end, (short) FitCourse.crc(result, start, end - start));
			}
			start = end + 2;
		}
		return Arrays.equals(file, result) ? file : result;
	}

	private void clear() {
		while (data.hasRemaining()) {
			int header = nextByte();
			if ((header & 0x80) != 0) {
				clearMessage(header >> 5 & 0x03);
			} else if ((header & 0x40) != 0) {
				definitions[header & 0x0F] = readDefinition((header & 0x20) != 0);
			} else {
				clearMessage(header & 0x0F);
			}
		}
	}

	private Definition readDefinition(boolean withDeveloperFields) {
		nextByte();
		ByteOrder order = nextByte() == 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
		int message = Short.toUnsignedInt(data.order(order).getShort());
		List<Field> fields = new ArrayList<>();
		for (int i = nextByte(); i > 0; i--) {
			fields.add(new Field(nextByte(), nextByte(), nextByte(), null));
		}
		if (withDeveloperFields) {
			for (int i = nextByte(); i > 0; i--) {
				// the type is part of the description, all bits set is unknown for most of them
				fields.add(new Field(nextByte(), nextByte(), BYTE, nextByte()));
			}
		}
		return new Definition(message, order, fields);
	}

	private void clearMessage(int number) {
		Definition definition = definitions[number];
		if (definition == null) {
			throw new IllegalArgumentException("A message without definition");
		}
		int start = data.position();
		// stands for unknown
		int event = 0xFF;
		for (Field field : definition.fields) {
			int position = skip(field);
			if (field.developer == null && field.number == 0 && field.size == 1) {
				event = Byte.toUnsignedInt(content[position]);
			}
		}
		if (definition.message == FIELD_DESCRIPTION) {
			readDescription(definition, start);
		}
		int position = start;
		for (Field field : definition.fields) {
			if (!isAllowed(definition.message, event, field)) {
				setUnknown(position, field, definition.order);
			}
			position += field.size;
		}
	}

	private boolean isAllowed(int message, int event, Field field) {
		if (field.developer != null) {
			return developerFields.contains(new DeveloperField(field.developer, field.number));
		}
		// shorter ones in other messages refer to it
		if (field.number == TIMESTAMP) {
			return true;
		}
		BitSet allowed = ALLOWED.get(message);
		if (allowed == null || !allowed.get(field.number)) {
			return false;
		}
		boolean eventData = message == EVENT && (field.number == 2 || field.number == 3);
		return !eventData || ALLOWED_EVENTS.get(event);
	}

	private void readDescription(Definition definition, int start) {
		int developer = -1;
		int number = -1;
		int nativeMessage = -1;
		int nativeField = -1;
		boolean named = false;
		boolean body = false;
		int position = start;
		for (Field field : definition.fields) {
			if (field.developer == null && field.size > 0) {
				switch (field.number) {
					case 0 -> developer = Byte.toUnsignedInt(content[position]);
					case 1 -> number = Byte.toUnsignedInt(content[position]);
					// name and unit
					case 3, 8 -> {
						String text = new String(content, position, field.size, StandardCharsets.UTF_8).replace("\0", "").strip();
						named |= field.number == 3 && !text.isEmpty();
						body |= BODY.matcher(text).find();
					}
					case 14 -> nativeMessage = field.size == 2
						? Short.toUnsignedInt(data.order(definition.order).getShort(position)) : -1;
					case 15 -> nativeField = Byte.toUnsignedInt(content[position]);
					default -> {
					}
				}
			}
			position += field.size;
		}
		// it can be the same as one of the usual fields, 255 stands for none
		BitSet allowed = ALLOWED.get(nativeMessage == -1 || nativeMessage == 0xFFFF ? RECORD : nativeMessage);
		if (nativeField != -1 && nativeField != 0xFF && nativeField != TIMESTAMP) {
			body |= allowed == null || !allowed.get(nativeField);
		}
		DeveloperField field = new DeveloperField(developer, number);
		if (named && !body) {
			developerFields.add(field);
		} else {
			developerFields.remove(field);
		}
	}

	/** @return where the field begins */
	private int skip(Field field) {
		int position = data.position();
		if (data.remaining() < field.size) {
			throw new BufferUnderflowException();
		}
		data.position(position + field.size);
		return position;
	}

	private void setUnknown(int position, Field field, ByteOrder order) {
		byte value = switch (field.type) {
			case STRING, UINT8Z, UINT16Z, UINT32Z, UINT64Z -> 0;
			default -> (byte) 0xFF;
		};
		Arrays.fill(content, position, position + field.size, value);
		int size = switch (field.type) {
			case SINT8 -> 1;
			case SINT16 -> 2;
			case SINT32 -> 4;
			case SINT64 -> 8;
			default -> 0;
		};
		// the largest number instead of -1
		for (int i = 0; size > 0 && i + size <= field.size; i += size) {
			content[position + i + (order == ByteOrder.BIG_ENDIAN ? 0 : size - 1)] = 0x7F;
		}
	}

	private int nextByte() {
		return Byte.toUnsignedInt(data.get());
	}
}
