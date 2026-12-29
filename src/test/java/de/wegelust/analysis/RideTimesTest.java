package de.wegelust.analysis;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RideTimesTest {

	private static final Instant START = Instant.parse("2026-05-01T10:00:00Z");
	private static final double METERS_PER_DEGREE = 111_195;

	private final List<Coordinate> line = new ArrayList<>();
	private final List<Instant> times = new ArrayList<>();
	private double meters = 0;
	private Instant now = START;

	@Test
	void findsPauseOfADeviceThatKeepsRecording() {
		ride(300, 6);
		stand(600);
		ride(300, 6);

		RideTimes result = result();

		assertThat(result.elapsed()).isEqualTo(Duration.ofSeconds(1199));
		assertThat(result.stops()).singleElement().satisfies(stop -> {
			assertThat(stop.duration()).isBetween(Duration.ofSeconds(595), Duration.ofSeconds(610));
			assertThat(stop.atMeters()).isBetween(1780.0, 1810.0);
		});
		assertThat(result.moving().plus(result.standing())).isEqualTo(result.elapsed());
	}

	@Test
	void findsPauseOfADeviceThatPausesByItself() {
		ride(300, 6);
		now = now.plusSeconds(900);
		meters += 30;
		add(0);
		ride(300, 6);

		assertThat(result().pauses(Duration.ofMinutes(5))).hasSize(1);
	}

	@Test
	void movingTheBikeDoesNotDivideAPause() {
		ride(60, 6);
		stand(300);
		ride(10, 3);
		stand(300);
		ride(60, 6);

		assertThat(result().stops()).hasSize(1);
	}

	@Test
	void shortStopIsNoPauseButNoRidingTimeEither() {
		ride(60, 6);
		stand(60);
		ride(60, 6);

		RideTimes result = result();

		assertThat(result.pauses(Duration.ofMinutes(5))).isEmpty();
		assertThat(result.standing()).isBetween(Duration.ofSeconds(55), Duration.ofSeconds(70));
	}

	@Test
	void slowClimbIsNoStop() {
		ride(600, 1.4);

		assertThat(result().stops()).isEmpty();
	}

	@Test
	void unknownWithoutTimes() {
		List<Coordinate> twoPoints = List.of(new Coordinate(8, 49), new Coordinate(8, 49.1));

		assertThat(RideTimes.of(twoPoints, List.of())).isEmpty();
		assertThat(RideTimes.of(twoPoints, Arrays.asList(START, null))).isEmpty();
		assertThat(RideTimes.of(twoPoints, List.of(START, START))).isEmpty();
	}

	private RideTimes result() {
		return RideTimes.of(line, times).orElseThrow();
	}

	private void ride(int seconds, double metersPerSecond) {
		for (int i = 0; i < seconds; i++) {
			now = now.plusSeconds(1);
			meters += metersPerSecond;
			add(0);
		}
	}

	/** The position jumps a bit, as it does with GPS. */
	private void stand(int seconds) {
		for (int i = 0; i < seconds; i++) {
			now = now.plusSeconds(1);
			add(i % 3 * 2);
		}
	}

	private void add(double error) {
		if (line.isEmpty()) {
			now = START;
		}
		line.add(new Coordinate(8, 49 + (meters + error) / METERS_PER_DEGREE));
		times.add(now);
	}
}
