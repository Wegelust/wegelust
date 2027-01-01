package de.wegelust.fit;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FitBodyDataTest {

	private static final List<Coordinate> LINE = List.of(new Coordinate(8.0, 49.0, 100.0), new Coordinate(8.1, 49.1));

	@Test
	void removesNothingButDataAboutTheBody() {
		byte[] file = FitFiles.withBodyData(142);
		byte[] cleaned = FitBodyData.remove(file);

		byte[] expected = FitFiles.withBodyData(0xFF);
		assertThat(Arrays.copyOf(cleaned, cleaned.length - 2)).isEqualTo(Arrays.copyOf(expected, expected.length - 2));
		// over everything including the checksum it is zero
		assertThat(FitCourse.crc(cleaned, 0, cleaned.length)).isZero();
		assertThat(FitBodyData.remove(cleaned)).isSameAs(cleaned);
	}

	@Test
	void alsoInFilesThatFollowEachOther() {
		byte[] ride = FitFiles.ride(Instant.parse("2026-05-01T10:00:00Z"), 5, LINE);
		ByteArrayOutputStream both = new ByteArrayOutputStream();
		both.writeBytes(ride);
		both.writeBytes(FitFiles.withBodyData(142));
		byte[] cleaned = FitBodyData.remove(both.toByteArray());

		assertThat(cleaned).startsWith(ride);
		assertThat(Arrays.copyOfRange(cleaned, ride.length, cleaned.length)).isEqualTo(FitBodyData.remove(FitFiles.withBodyData(142)));
	}

	@Test
	void damagedFilesNeverCauseOtherExceptions() {
		byte[] file = FitFiles.withBodyData(142);
		for (int length = 12; length < file.length - 2; length++) {
			byte[] part = Arrays.copyOf(file, length);
			assertThatThrownBy(() -> FitBodyData.remove(part)).isInstanceOf(IllegalArgumentException.class);
		}
		for (int i = 14; i < file.length; i++) {
			for (int value : new int[]{0, 0x41, 0x7F, 0xFF}) {
				byte[] changed = file.clone();
				changed[i] = (byte) value;
				try {
					FitBodyData.remove(changed);
				} catch (IllegalArgumentException e) {
					// that is how it should fail
				}
			}
		}
	}
}
