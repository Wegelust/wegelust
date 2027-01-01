package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteFollowerTest {

	private static final Coordinate A = new Coordinate(8, 49);
	private static final Coordinate B = new Coordinate(8, 49.05);
	private static final Coordinate C = new Coordinate(8.08, 49.05);
	private static final Coordinate D = new Coordinate(8.08, 49);

	private RouteService routes;

	@AfterEach
	void shutdown() {
		routes.close();
	}

	@Test
	void oneWaypointIsEnoughForACorner() {
		RouteFollower.Followed followed = follow((from, to, _) -> leg(from, to), line(A, B, C));

		assertThat(followed.mode()).isEqualTo(RouteMode.A_TO_B);
		assertThat(followed.waypoints()).hasSize(3);
		assertThat(Geo.distance(followed.waypoints().get(1).toCoordinate(), B)).isLessThan(60);
	}

	@Test
	void recognizesARoundTrip() {
		RouteFollower.Followed followed = follow((from, to, _) -> leg(from, to), line(A, B, C, D, new Coordinate(8.001, 49)));

		assertThat(followed.mode()).isEqualTo(RouteMode.ROUND_TRIP);
		assertThat(followed.waypoints()).hasSize(4);
		assertThat(followed.waypoints().getFirst().toCoordinate()).isEqualTo(A);
	}

	/** Every waypoint on the missing way would lead there and back again. */
	@Test
	void doesNotGoBackAndForthWhereAWayIsMissing() {
		RouteFollower.Followed followed = follow((from, to, _) -> {
			Coordinate start = new Coordinate(8, from.lat());
			Coordinate end = new Coordinate(8, to.lat());
			return leg(from, start, end, to);
		}, line(A, new Coordinate(8, 49.02), new Coordinate(8.002, 49.021), new Coordinate(8.002, 49.029), new Coordinate(8, 49.03), B));

		assertThat(followed.waypoints()).hasSizeLessThanOrEqualTo(4)
			.allSatisfy(waypoint -> assertThat(waypoint.lon()).isLessThan(8.001));
	}

	@Test
	void avoidsPointsThatCanNotBeReached() {
		RouteFollower.Followed followed = follow((from, to, _) -> {
			if (Stream.of(from, to).anyMatch(point -> point.lat() > 49.02 && point.lat() < 49.03)) {
				throw RoutingException.noRoute("Kein Weg");
			}
			return leg(from, to);
		}, line(A, B));

		assertThat(followed.waypoints()).noneMatch(waypoint -> waypoint.lat() > 49.02 && waypoint.lat() < 49.03);
	}

	@Test
	void tellsIfRoutesCanNotBeCalculated() {
		assertThatThrownBy(() -> follow((_, _, _) -> {
			throw RoutingException.unavailable("Nicht erreichbar", null);
		}, line(A, B))).isInstanceOf(RoutingException.class).hasMessage("Nicht erreichbar");
	}

	private RouteFollower.Followed follow(RoutingProvider provider, List<Coordinate> line) {
		routes = new RouteService(provider, 4);
		return new RouteFollower(routes).follow(line, BikeProfile.ROAD_QUIET, false);
	}

	private static RoutingProvider.Leg leg(Coordinate... points) {
		return new RoutingProvider.Leg(List.of(points), 0);
	}

	/** With a point about every 20 meters. */
	private static List<Coordinate> line(Coordinate... corners) {
		List<Coordinate> line = new ArrayList<>(List.of(corners[0]));
		for (int i = 1; i < corners.length; i++) {
			Coordinate from = corners[i - 1];
			Coordinate to = corners[i];
			int steps = (int) Math.ceil(Geo.distance(from, to) / 20);
			for (int step = 1; step <= steps; step++) {
				double share = (double) step / steps;
				line.add(new Coordinate(from.lon() + share * (to.lon() - from.lon()), from.lat() + share * (to.lat() - from.lat())));
			}
		}
		return line;
	}
}
