package de.wegelust.picture;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PassingTimeTest {

	private static final Instant START = Instant.parse("2026-05-01T10:00:00Z");
	/** One point each minute, about 220 m apart. */
	private static final List<Coordinate> THERE = IntStream.rangeClosed(0, 20).mapToObj(i -> new Coordinate(8, 49 + i * 0.002)).toList();

	private static List<Instant> times(int count) {
		return IntStream.range(0, count).mapToObj(i -> START.plusSeconds(60L * i)).toList();
	}

	@Test
	void isTheTimeOfTheNearestPoint() {
		assertThat(PassingTime.of(new Coordinate(8.0001, 49.0101), THERE, times(21))).isEqualTo(START.plusSeconds(300));
	}

	@Test
	void isUnknownIfTheRidePassedSeveralTimes() {
		List<Coordinate> thereAndBack = Stream.concat(THERE.stream(), THERE.reversed().stream()).toList();
		assertThat(PassingTime.of(new Coordinate(8, 49.01), thereAndBack, times(42))).isNull();
	}

	@Test
	void isUnknownFarAwayOrWithoutTimes() {
		assertThat(PassingTime.of(new Coordinate(8.1, 49.01), THERE, times(21))).isNull();
		assertThat(PassingTime.of(new Coordinate(8, 49.01), THERE, List.of())).isNull();
	}
}
