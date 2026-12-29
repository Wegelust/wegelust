package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteServiceTest {

	private static final Waypoint A = new Waypoint(8, 49, null, null);
	private static final Waypoint B = new Waypoint(8, 49.1, null, null);
	private static final Waypoint C = new Waypoint(8.1, 49.1, null, null);

	private final RouteService service = new RouteService((from, to, _) ->
		new RoutingProvider.Leg(List.of(from, to), 10), 4);

	@AfterEach
	void shutdown() {
		service.close();
	}

	@Test
	void joinsLegsWithoutRepeatingWaypoints() {
		Route route = service.calculate(List.of(A, B, C), RouteMode.A_TO_B, BikeProfile.GRAVEL_FAST);

		assertThat(route.coordinates())
			.containsExactly(new Coordinate(8, 49), new Coordinate(8, 49.1), new Coordinate(8.1, 49.1));
		assertThat(route.ascentMeters()).isEqualTo(20);
		assertThat(route.legAscents()).containsExactly(10.0, 10.0);
		assertThat(route.waypointDistances()).hasSize(3).startsWith(0.0).endsWith(route.distanceMeters());
	}

	@Test
	void roundTripReturnsToStart() {
		Route route = service.calculate(List.of(A, B), RouteMode.ROUND_TRIP, BikeProfile.ROAD_QUIET);

		assertThat(route.coordinates()).startsWith(new Coordinate(8, 49)).endsWith(new Coordinate(8, 49));
		assertThat(route.waypointDistances()).hasSize(3);
	}

	@Test
	void needsTwoWaypoints() {
		assertThatThrownBy(() -> service.calculate(List.of(A), RouteMode.ROUND_TRIP, BikeProfile.ROAD_QUIET))
			.isInstanceOf(RoutingException.class);
	}

	@Test
	void passesOnRoutingErrors() {
		RouteService failing = new RouteService((_, _, _) -> {
			throw RoutingException.noRoute("Kein Weg");
		}, 4);
		assertThatThrownBy(() -> failing.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET))
			.isInstanceOf(RoutingException.class).hasMessage("Kein Weg");
		failing.close();
	}
}
