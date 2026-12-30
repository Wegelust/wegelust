package de.wegelust.fit;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FitActivityTest {

	private static final Instant START = Instant.parse("2026-05-01T10:00:00Z");
	private static final List<Coordinate> LINE = List.of(new Coordinate(8.0, 49.0, 100.0), new Coordinate(-8.5, -49.1));

	@Test
	void readsPointsWithTimesAndElevations() {
		FitActivity activity = FitActivity.read(FitFiles.ride(START, 5, LINE));

		assertThat(activity.track().coordinates()).isEqualTo(LINE);
		assertThat(activity.track().times()).containsExactly(START, START.plusSeconds(5));
		assertThat(activity.track().name()).isNull();
		assertThat(activity.kind()).isNull();
	}

	@Test
	void leavesOutPointsWithoutPosition() {
		byte[] file = FitFiles.file(4, 46, START, 5, Arrays.asList(null, LINE.get(0), null, LINE.get(1)));
		FitActivity activity = FitActivity.read(file);

		assertThat(activity.track().coordinates()).isEqualTo(LINE);
		assertThat(activity.track().times()).containsExactly(START.plusSeconds(5), START.plusSeconds(15));
		assertThat(activity.kind()).isEqualTo(FitActivity.Kind.GRAVEL);
	}

	@Test
	void recognizesMountainBikes() {
		for (int subSport : new int[]{8, 9, 47}) {
			assertThat(FitActivity.read(FitFiles.file(4, subSport, START, 5, List.copyOf(LINE))).kind()).isEqualTo(FitActivity.Kind.MOUNTAIN);
		}
	}

	@Test
	void readsShortTimestampsBigEndianAndEnhancedAltitudes() {
		ByteArrayOutputStream data = new ByteArrayOutputStream();
		data.writeBytes(new byte[]{0x40, 0, 0, 0, 0, 2, 0, 1, 0, (byte) 253, 4, (byte) 0x86, 0, 4});
		// 5 bits of the time are 11110, so 00001 is 3 seconds later
		long time = (START.getEpochSecond() - 631_065_600) & ~0x1FL | 0x1E;
		data.writeBytes(ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt((int) time).array());
		data.writeBytes(new byte[]{0x41, 0, 1, 0, 20, 3, 0, 4, (byte) 0x85, 1, 4, (byte) 0x85, 78, 4, (byte) 0x86});
		data.writeBytes(ByteBuffer.allocate(13).put((byte) (0x80 | 1 << 5 | 1))
			.putInt(FitFiles.semicircles(49)).putInt(FitFiles.semicircles(8)).putInt((1200 + 500) * 5).array());
		FitActivity activity = FitActivity.read(FitFiles.withHeader(data.toByteArray()));

		assertThat(activity.track().coordinates()).containsExactly(new Coordinate(8, 49, 1200.0));
		assertThat(activity.track().times()).containsExactly(Instant.ofEpochSecond(631_065_600 + time + 3));
	}

	@Test
	void rejectsCourses() {
		assertThatThrownBy(() -> FitActivity.read(FitCourse.write("Albtal", LINE, List.of(), 25, START)))
			.isInstanceOf(IllegalArgumentException.class).hasMessage("Not a recorded activity");
	}

	@Test
	void damagedFilesNeverCauseOtherExceptions() {
		byte[] file = FitFiles.ride(START, 5, LINE);
		for (int length = 0; length < file.length - 2; length++) {
			byte[] part = Arrays.copyOf(file, length);
			assertThatThrownBy(() -> FitActivity.read(part)).isInstanceOf(IllegalArgumentException.class);
		}
		for (int i = 14; i < file.length; i++) {
			for (int value : new int[]{0, 0x41, 0x7F, 0xFF}) {
				byte[] changed = file.clone();
				changed[i] = (byte) value;
				try {
					FitActivity.read(changed);
				} catch (IllegalArgumentException e) {
					// that is how it should fail
				}
			}
		}
	}
}
