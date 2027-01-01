package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class SectionSearchTest {

	private static final Duration LONG = Duration.ofSeconds(30);
	/** About 11 km to the north each. */
	private static final Waypoint START = new Waypoint(8.4, 49, "Zuhause", null);
	private static final Waypoint MIDDLE = new Waypoint(8.4, 49.1, null, null);
	private static final Waypoint BAKERY = new Waypoint(8.4, 49.1, null, "node/1");
	private static final Waypoint DESTINATION = new Waypoint(8.4, 49.2, null, null);

	private RouteService routes;

	@AfterEach
	void shutdown() {
		if (routes != null) {
			routes.close();
		}
	}

	@Test
	void onlyThePartBetweenTheEndsChanges() {
		Section section = section(List.of(START, MIDDLE, DESTINATION), RouteMode.A_TO_B, 5_000, 17_000);

		assertThat(section.before()).hasSize(2).startsWith(START);
		assertThat(section.places()).isEmpty();
		assertThat(section.after()).hasSize(2).endsWith(DESTINATION);
		assertThat(Geo.length(section.line())).isCloseTo(12_000, within(250.0));
		assertThat(section.start()).isEqualTo(section.before().getLast().toCoordinate());
		assertThat(section.end()).isEqualTo(section.after().getFirst().toCoordinate());
		assertThat(section.waypointsWith(List.of(BAKERY))).hasSize(5).contains(BAKERY).doesNotContain(MIDDLE);
	}

	@Test
	void beginsAndEndsAtWaypointsNearby() {
		Section section = section(List.of(START, MIDDLE, DESTINATION), RouteMode.A_TO_B, 100, 11_000);

		assertThat(section.before()).containsExactly(START);
		assertThat(section.after()).containsExactly(MIDDLE, DESTINATION);
	}

	@Test
	void mayEndWhereARoundTripReturns() {
		Waypoint east = new Waypoint(8.5, 49.1, null, null);
		double length = routeOf(List.of(START, MIDDLE, east), RouteMode.ROUND_TRIP).distanceMeters();
		Section section = section(List.of(START, MIDDLE, east), RouteMode.ROUND_TRIP, 11_100, length - 50);

		assertThat(section.before()).containsExactly(START, MIDDLE);
		assertThat(section.after()).isEmpty();
		assertThat(section.end()).isEqualTo(START.toCoordinate());
	}

	@Test
	void findsDifferentWaysThatAreNotMuchLonger() {
		SectionSearch.Result result = search(SectionSearchTest::straight, List.of(START, DESTINATION), Criteria.Ways.NEW, none());

		assertThat(result.best()).hasSize(3).allSatisfy(way -> {
			assertThat(way.distance()).isLessThan(12_000 * 1.6);
			assertThat(way.riddenShare()).isNull();
			assertThat(way.between()).isNotEmpty();
		});
		assertThat(Grid.similarity(result.best().get(0).cells(), result.best().get(1).cells())).isLessThan(0.7);
	}

	@Test
	void findsOtherWaysForAWholeRoundTrip() {
		List<Waypoint> waypoints = List.of(START, MIDDLE, new Waypoint(8.55, 49.1, null, null));
		double length = routeOf(waypoints, RouteMode.ROUND_TRIP).distanceMeters();
		Section section = section(waypoints, RouteMode.ROUND_TRIP, 0, length);

		assertThat(section.isLoop()).isTrue();
		assertThat(run(section, Criteria.Ways.NEW, none()).best()).isNotEmpty().allSatisfy(way -> {
			assertThat(way.between()).hasSizeGreaterThan(1);
			assertThat(way.distance()).isCloseTo(length, within(12_000.0));
			assertThat(section.waypointsWith(way.between())).startsWith(START);
		});
	}

	@Test
	void prefersNewWays() {
		// all ways in the west, and the previous one
		RiddenWays west = RiddenWays.of(IntStream.rangeClosed(0, 200)
			.mapToObj(i -> line(new Coordinate(8.4 - i * 0.0004, 49), new Coordinate(8.4 - i * 0.0004, 49.2))).toList());

		SectionCandidate best = search(SectionSearchTest::straight, List.of(START, DESTINATION), Criteria.Ways.NEW, west).best().getFirst();

		assertThat(best.riddenShare()).isLessThan(0.2);
		assertThat(best.between()).allSatisfy(point -> assertThat(point.lon()).isGreaterThan(8.4));
	}

	@Test
	void stillLeadsToPlacesOnTheWay() {
		SectionSearch.Result result = search(SectionSearchTest::straight, List.of(START, BAKERY, DESTINATION), Criteria.Ways.NEW, none());

		assertThat(result.best()).isNotEmpty().allSatisfy(way -> {
			assertThat(way.between()).contains(BAKERY);
			assertThat(way.coordinates()).contains(BAKERY.toCoordinate());
		});
	}

	@Test
	void aTripStillStaysOvernightWithoutALodging() {
		Waypoint tent = new Waypoint(8.4, 49.1, null, null, 2);

		Section section = section(List.of(START, tent, DESTINATION), RouteMode.MULTI_DAY, 5_000, 17_000);

		assertThat(section.places()).containsExactly(tent);
	}

	@Test
	void gravelIsNoAlternativeForRoadBikes() {
		RoutingProvider gravelNextToTheRoad = (from, to, _) -> {
			boolean onRoad = Math.abs(from.lon() - 8.4) < 0.0001 && Math.abs(to.lon() - 8.4) < 0.0001;
			List<Coordinate> line = line(from, to);
			return new RoutingProvider.Leg(line, 0, List.of(new SurfaceSection(onRoad ? Surface.ASPHALT : Surface.COARSE_GRAVEL, 0, Geo.length(line))));
		};

		assertThat(search(gravelNextToTheRoad, List.of(START, DESTINATION), Criteria.Ways.NEW, none()).best()).isEmpty();
	}

	@Test
	void tellsThatTheRoutingIsNotAvailable() {
		Section section = section(List.of(START, DESTINATION), RouteMode.A_TO_B, 5_000, 17_000);
		shutdown();
		routes = new RouteService((_, _, _) -> {
			throw RoutingException.unavailable("BRouter ist nicht erreichbar.", null);
		}, 4);

		assertThatThrownBy(() -> run(section, Criteria.Ways.NEW, none())).isInstanceOf(RoutingException.class);
	}

	private SectionSearch.Result search(RoutingProvider provider, List<Waypoint> waypoints, Criteria.Ways ways, RiddenWays ridden) {
		Section section = section(waypoints, RouteMode.A_TO_B, 5_000, 17_000);
		shutdown();
		routes = new RouteService(provider, 4);
		return run(section, ways, ridden);
	}

	private SectionSearch.Result run(Section section, Criteria.Ways ways, RiddenWays ridden) {
		return new SectionSearch(routes, ridden, section, BikeProfile.ROAD_QUIET, ways, 3, 80, () -> false, new Random(1)).run(LONG, 1);
	}

	private Section section(List<Waypoint> waypoints, RouteMode mode, double from, double to) {
		return Section.of(waypoints, mode, routeOf(waypoints, mode), from, to);
	}

	private Route routeOf(List<Waypoint> waypoints, RouteMode mode) {
		shutdown();
		routes = new RouteService(SectionSearchTest::straight, 4);
		return routes.calculate(waypoints, mode, BikeProfile.ROAD_QUIET);
	}

	private static RiddenWays none() {
		return RiddenWays.of(List.of());
	}

	private static RoutingProvider.Leg straight(Coordinate from, Coordinate to, BikeProfile profile) {
		return new RoutingProvider.Leg(line(from, to), 0);
	}

	private static List<Coordinate> line(Coordinate from, Coordinate to) {
		return IntStream.rangeClosed(0, 100)
			.mapToObj(i -> i == 100 ? to : new Coordinate(from.lon() + i / 100.0 * (to.lon() - from.lon()),
				from.lat() + i / 100.0 * (to.lat() - from.lat()))).toList();
	}
}
