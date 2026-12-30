package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CompletableFuture;
import java.util.List;
import java.util.stream.IntStream;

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
	void joinsSurfacesOfLegs() {
		RouteService surfaces = new RouteService((from, to, _) -> {
			double length = Geo.distance(from, to);
			return new RoutingProvider.Leg(List.of(from, to), 0, from.lat() == to.lat() ? List.of()
				: List.of(new SurfaceSection(Surface.SAND, 0, 1000), new SurfaceSection(Surface.ASPHALT, 1000, length)));
		}, 4);

		Route route = surfaces.calculate(List.of(A, B, C, B), RouteMode.ROUND_TRIP, BikeProfile.GRAVEL_FAST);

		double leg = route.waypointDistances().get(1);
		double back = route.waypointDistances().get(3);
		assertThat(route.surfaces()).containsExactly(
			new SurfaceSection(Surface.SAND, 0, 1000), new SurfaceSection(Surface.ASPHALT, 1000, leg),
			new SurfaceSection(Surface.UNKNOWN, leg, back),
			new SurfaceSection(Surface.SAND, back, back + 1000), new SurfaceSection(Surface.ASPHALT, back + 1000, route.distanceMeters()));
		surfaces.close();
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
	void manyWaypointsDoNotKeepOthersWaiting() throws Exception {
		AtomicInteger calculated = new AtomicInteger();
		RouteService slow = new RouteService((from, to, _) -> {
			calculated.incrementAndGet();
			sleep(20);
			if (from.lon() == 7) {
				throw RoutingException.noRoute("Kein Weg");
			}
			return new RoutingProvider.Leg(List.of(from, to), 0);
		}, 4);
		List<Waypoint> many = IntStream.range(0, 300).mapToObj(i -> new Waypoint(8, 49 + i / 1000.0, null, null)).toList();
		CompletableFuture<Route> route = CompletableFuture.supplyAsync(() -> slow.calculate(many, RouteMode.A_TO_B, BikeProfile.ROAD_QUIET));
		sleep(100);
		slow.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET);
		assertThat(calculated).hasValueLessThan(200);
		assertThat(route.get().waypointDistances()).hasSize(300).isSorted();

		calculated.set(0);
		List<Waypoint> failing = new ArrayList<>(many);
		failing.set(1, new Waypoint(7, 49, null, null));
		assertThatThrownBy(() -> slow.calculate(failing, RouteMode.A_TO_B, BikeProfile.ROAD_QUIET)).hasMessage("Kein Weg");
		sleep(100);
		assertThat(calculated).hasValueLessThan(10);
		slow.close();
	}

	private static void sleep(int millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	void waypointsMustNotBeTooFarApart() {
		List<Waypoint> far = List.of(A, new Waypoint(-120, 40, null, null));
		assertThatThrownBy(() -> service.calculate(far, RouteMode.A_TO_B, BikeProfile.ROAD_QUIET)).hasMessageContaining("zu weit");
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
