package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
	void measuresHowManyLegsAreRemembered() {
		SimpleMeterRegistry metrics = new SimpleMeterRegistry();
		service.bindTo(metrics);
		service.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.GRAVEL_FAST);
		service.calculate(List.of(A, B, C), RouteMode.A_TO_B, BikeProfile.GRAVEL_FAST);

		assertThat(metrics.get("wegelust.planned.legs").tag("source", "calculated").functionCounter().count()).isEqualTo(2);
		assertThat(metrics.get("wegelust.planned.legs").tag("source", "remembered").functionCounter().count()).isEqualTo(1);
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

	/** Also if the visitors stop their calculations, because BRouter goes on with the legs. */
	@Test
	@Timeout(20)
	void theDemoLeavesThreadsToOthers() {
		CompletableFuture<Void> finish = new CompletableFuture<>();
		AtomicInteger demoLegs = new AtomicInteger();
		RouteService busy = new RouteService((from, to, _) -> {
			if (from.lat() > 50) {
				demoLegs.incrementAndGet();
				finish.join();
			}
			return new RoutingProvider.Leg(List.of(from, to), 10);
		}, 4);
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			for (int i = 0; i < 6; i++) {
				List<Waypoint> waypoints = List.of(new Waypoint(8, 51 + i * 0.1, null, null), new Waypoint(8.1, 51 + i * 0.1, null, null));
				CompletableFuture<Void> stopped = new CompletableFuture<>();
				threads.submit(() -> busy.calculateForDemo(waypoints, RouteMode.A_TO_B, BikeProfile.GRAVEL_FAST, stopped));
				sleep(30);
				stopped.complete(null);
			}

			assertThat(busy.calculate(List.of(A, B, C), RouteMode.A_TO_B, BikeProfile.GRAVEL_FAST).legAscents()).hasSize(2);
			assertThat(demoLegs).hasValue(2);
			finish.complete(null);
		} finally {
			finish.complete(null);
			busy.close();
		}
	}

	/** A new route along a ride needs many legs at the same time. */
	@Test
	@Timeout(20)
	void followingALineInTheDemoLeavesThreadsToSearches() throws Exception {
		CompletableFuture<Void> finish = new CompletableFuture<>();
		AtomicInteger demoLegs = new AtomicInteger();
		RouteService busy = new RouteService((from, to, _) -> {
			if (from.lat() > 50) {
				demoLegs.incrementAndGet();
				finish.join();
			}
			return new RoutingProvider.Leg(List.of(from, to), 10);
		}, 4);
		List<Coordinate> line = IntStream.range(0, 1000).mapToObj(i -> new Coordinate(8, 51 + i * 0.001)).toList();
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			threads.submit(() -> new RouteFollower(busy).follow(line, BikeProfile.GRAVEL_FAST, true));
			sleep(200);

			List<Coordinate> stops = List.of(new Coordinate(8, 49), new Coordinate(8.1, 49), new Coordinate(8.2, 49));
			Future<List<RoutingProvider.Leg>> search = threads.submit(() -> busy.calculateLegs(stops, BikeProfile.GRAVEL_FAST, () -> false));
			try {
				assertThat(search.get(5, TimeUnit.SECONDS)).hasSize(2);
				assertThat(demoLegs).hasValue(2);
			} finally {
				// otherwise the threads would never end
				finish.complete(null);
			}
		} finally {
			busy.close();
		}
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

	@Test
	void triesFailedLegsAgain() {
		AtomicInteger calculated = new AtomicInteger();
		RouteService unreliable = new RouteService((from, to, _) -> {
			if (calculated.incrementAndGet() == 1) {
				throw RoutingException.unavailable("Nicht erreichbar", null);
			}
			return new RoutingProvider.Leg(List.of(from, to), 0);
		}, 4);
		assertThatThrownBy(() -> unreliable.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET)).hasMessage("Nicht erreichbar");
		assertThat(unreliable.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET).coordinates()).hasSize(2);
		unreliable.close();
	}

	@Test
	void doesNotRememberMoreThanFitsIntoTheMemory() {
		AtomicInteger calculated = new AtomicInteger();
		RouteService large = new RouteService((from, to, _) -> {
			calculated.incrementAndGet();
			return new RoutingProvider.Leg(Collections.nCopies(600_000, from), 0);
		}, 1);
		for (int round = 0; round < 2; round++) {
			large.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET);
			large.calculate(List.of(B, C), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET);
		}
		// which one is forgotten does not matter
		assertThat(calculated).hasValueGreaterThan(2);
		large.close();
	}

	@Test
	void backgroundWaitsForThoseWhoArePlanning() throws Exception {
		Coordinate planned = new Coordinate(1, 49);
		CountDownLatch planning = new CountDownLatch(1);
		CountDownLatch finish = new CountDownLatch(1);
		AtomicInteger inBackground = new AtomicInteger();
		RouteService shared = new RouteService((from, to, _) -> {
			if (from.equals(planned)) {
				planning.countDown();
				await(finish);
			} else {
				inBackground.incrementAndGet();
			}
			return new RoutingProvider.Leg(List.of(from, to), 0);
		}, 4);
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			Future<?> route = threads.submit(() -> shared.calculate(
				List.of(new Waypoint(1, 49, null, null), new Waypoint(2, 49, null, null)), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET));
			planning.await();
			Future<List<RoutingProvider.Leg>> legs = threads.submit(() -> shared.findLegsWhenIdle(
				List.of(List.of(new Coordinate(3, 49), new Coordinate(4, 49)), List.of(new Coordinate(4, 49), new Coordinate(5, 49))),
				BikeProfile.ROAD_QUIET, 1));
			Thread.sleep(100);
			assertThat(inBackground).hasValue(0);
			finish.countDown();
			route.get();
			assertThat(legs.get()).hasSize(2);
		} finally {
			shared.close();
		}
	}

	@Test
	void backgroundGivesUpOneLegThatNeverEnds() throws Exception {
		Coordinate endless = new Coordinate(3, 49);
		CountDownLatch finish = new CountDownLatch(1);
		RouteService service = new RouteService((from, to, _) -> {
			if (from.equals(endless)) {
				await(finish);
			}
			return new RoutingProvider.Leg(List.of(from, to), 0);
		}, 4, Duration.ofMillis(50));
		List<Coordinate> stuck = List.of(endless, new Coordinate(4, 49));
		List<Coordinate> other = List.of(new Coordinate(4, 49), new Coordinate(5, 49));
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			assertThat(service.findLegsWhenIdle(List.of(stuck, other), BikeProfile.ROAD_QUIET, 1)).extracting(leg -> leg.coordinates().size())
				.containsExactly(0, 2);
			// the first one still occupies BRouter
			Future<List<RoutingProvider.Leg>> second = threads.submit(() -> service.findLegsWhenIdle(List.of(stuck), BikeProfile.ROAD_QUIET, 1));
			Thread.sleep(200);
			assertThat(second.isDone()).isFalse();
			finish.countDown();
			assertThat(second.get().getFirst().coordinates()).hasSize(2);
		} finally {
			finish.countDown();
			service.close();
		}
	}

	@Test
	@Timeout(20)
	void aStoppedRouteEndsAtOnceAndStartsNoFurtherLegs() throws Exception {
		AtomicInteger started = new AtomicInteger();
		CountDownLatch running = new CountDownLatch(1);
		CountDownLatch finish = new CountDownLatch(1);
		RouteService slow = new RouteService((from, to, _) -> {
			started.incrementAndGet();
			running.countDown();
			await(finish);
			return new RoutingProvider.Leg(List.of(from, to), 0);
		}, 2);
		CompletableFuture<Void> stopped = new CompletableFuture<>();
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			Future<Route> route = threads.submit(() -> slow.calculate(List.of(A, B, C), RouteMode.ROUND_TRIP, BikeProfile.ROAD_QUIET, stopped));
			running.await();
			stopped.complete(null);
			assertThatThrownBy(route::get).hasCauseInstanceOf(CancellationException.class);

			finish.countDown();
			Thread.sleep(100);
			assertThat(started).hasValue(1);
		} finally {
			finish.countDown();
			slow.close();
		}
	}

	@Test
	@Timeout(20)
	void aChangedRouteUsesTheLegsOfTheStoppedOne() throws Exception {
		List<Coordinate> started = new CopyOnWriteArrayList<>();
		CountDownLatch running = new CountDownLatch(1);
		CountDownLatch finish = new CountDownLatch(1);
		RouteService slow = new RouteService((from, to, _) -> {
			started.add(from);
			running.countDown();
			await(finish);
			return new RoutingProvider.Leg(List.of(from, to), 0);
		}, 4);
		CompletableFuture<Void> stopped = new CompletableFuture<>();
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			Future<Route> first = threads.submit(() -> slow.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET, stopped));
			running.await();
			stopped.complete(null);
			assertThatThrownBy(first::get).hasCauseInstanceOf(CancellationException.class);

			Future<Route> second = threads.submit(() -> slow.calculate(List.of(A, B, C), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET));
			Thread.sleep(100);
			finish.countDown();
			assertThat(second.get().waypointDistances()).hasSize(3);
			assertThat(started).containsExactlyInAnyOrder(A.toCoordinate(), B.toCoordinate());

			// they are kept, but not for another bike
			slow.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.ROAD_QUIET);
			assertThat(started).hasSize(2);
			slow.calculate(List.of(A, B), RouteMode.A_TO_B, BikeProfile.GRAVEL_FAST);
			assertThat(started).hasSize(3);
		} finally {
			finish.countDown();
			slow.close();
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
