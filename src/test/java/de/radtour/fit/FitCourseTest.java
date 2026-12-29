package de.radtour.fit;

import de.radtour.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FitCourseTest {

	private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");
	private static final List<Coordinate> LINE = List.of(new Coordinate(8.0, 49.0, 100.0), new Coordinate(8.0, 49.1, 150.0));
	/** One byte for the number of the message, the others for its fields. */
	private static final int RECORD_SIZE = 1 + 18;
	private static final int EVENT_SIZE = 1 + 7;

	@Test
	void hasValidHeaderAndChecksums() {
		byte[] file = FitCourse.write("Albtal", LINE, 25, NOW);
		ByteBuffer buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);

		assertThat(new String(file, 8, 4, StandardCharsets.US_ASCII)).isEqualTo(".FIT");
		assertThat(buffer.getInt(4)).isEqualTo(file.length - 16);
		assertThat(Short.toUnsignedInt(buffer.getShort(12))).isEqualTo(FitCourse.crc(file, 0, 12));
		assertThat(Short.toUnsignedInt(buffer.getShort(file.length - 2))).isEqualTo(FitCourse.crc(file, 14, file.length - 16));
	}

	@Test
	void containsThePoints() {
		byte[] file = FitCourse.write("Albtal", LINE, 25, NOW);
		ByteBuffer last = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
		last.position(file.length - 2 - EVENT_SIZE - RECORD_SIZE + 1);

		// 11.1 km with 25 km/h
		assertThat(last.getInt() - (NOW.getEpochSecond() - 631_065_600)).isBetween(1595L, 1605L);
		assertThat(last.getInt() * 180.0 / (1L << 31)).isBetween(49.0999999, 49.1000001);
		assertThat(last.getInt() * 180.0 / (1L << 31)).isBetween(7.9999999, 8.0000001);
		assertThat(last.getInt()).isBetween(1_111_000, 1_113_000);
		assertThat(last.getShort() / 5.0 - 500).isEqualTo(150);
	}

	@Test
	void unknownElevationsAreMarked() {
		byte[] file = FitCourse.write("Albtal", List.of(new Coordinate(8, 49), new Coordinate(8, 49.1)), 18, NOW);

		assertThat(ByteBuffer.wrap(file).getShort(file.length - 2 - EVENT_SIZE - 2)).isEqualTo((short) 0xFFFF);
	}

	@Test
	void longNamesAreCutBetweenCharacters() {
		String file = new String(FitCourse.write("ä".repeat(40), LINE, 25, NOW), StandardCharsets.UTF_8);

		assertThat(file).contains("ä".repeat(24) + "\0").doesNotContain("ä".repeat(25));
	}

	@Test
	void needsALine() {
		assertThatThrownBy(() -> FitCourse.write("Albtal", LINE.subList(0, 1), 25, NOW))
			.isInstanceOf(IllegalArgumentException.class);
	}
}
