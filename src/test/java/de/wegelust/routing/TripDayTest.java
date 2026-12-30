package de.wegelust.routing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TripDayTest {

	private static final Route ROUTE = new Route(List.of(), 200_000, 1000,
		List.of(0.0, 30_000.0, 80_000.0, 150_000.0, 200_000.0), List.of(100.0, 200.0, 300.0, 400.0), List.of());

	@Test
	void nightsDivideTheRouteIntoDays() {
		assertThat(TripDay.of(waypoints(0, 0, 1, 1, 0), ROUTE)).containsExactly(
			new TripDay(1, 0, 80_000, 300, 2, 1),
			new TripDay(2, 80_000, 150_000, 300, 3, 1),
			new TripDay(3, 150_000, 200_000, 400, 4, 0));
	}

	@Test
	void furtherNightsAreDaysOfRestThatAreCounted() {
		List<TripDay> days = TripDay.of(waypoints(0, 0, 3, 0, 0), ROUTE);

		assertThat(days).extracting(TripDay::number).containsExactly(1, 4);
		assertThat(days).extracting(TripDay::restDays).containsExactly(2, 0);
	}

	@Test
	void nightsAtStartAndDestinationDoNotCount() {
		assertThat(TripDay.of(waypoints(2, 0, 0, 0, 1), ROUTE))
			.containsExactly(new TripDay(1, 0, 200_000, 1000, 4, 0));
	}

	private static List<Waypoint> waypoints(int... nights) {
		return java.util.Arrays.stream(nights).mapToObj(count -> new Waypoint(8, 49, null, null, count)).toList();
	}
}
