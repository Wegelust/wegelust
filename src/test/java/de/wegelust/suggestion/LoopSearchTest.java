package de.wegelust.suggestion;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Trail;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.ToDoubleFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class LoopSearchTest {

	private static final Coordinate START = new Coordinate(8.4, 49);
	private static final Duration LONG = Duration.ofSeconds(30);

	private RouteService routes;

	@AfterEach
	void shutdown() {
		if (routes != null) {
			routes.close();
		}
	}

	@Test
	void findsDifferentRoundTripsOfTheWantedLength() {
		LoopSearch.Result result = search(LoopSearchTest::straight, null, Criteria.Ways.NEW, RiddenWays.of(List.of()))
			.run(LONG, LONG, 2);

		assertThat(result.best()).hasSize(6).allSatisfy(loop -> {
			assertThat(loop.distance()).isBetween(55_000.0, 65_000.0);
			assertThat(loop.waypoints()).hasSize(4).startsWith(START);
			assertThat(loop.riddenShare()).isNull();
		});
	}

	@Test
	void findsTheHillsByItself() {
		LoopSearch.Result result = search(LoopSearchTest::hillyInTheSouth, new Criteria.Target(800, 100),
			Criteria.Ways.NEW, RiddenWays.of(List.of())).run(LONG, LONG, 1);

		Candidate best = result.best().getFirst();
		assertThat(best.fits()).isTrue();
		assertThat(best.waypoints()).anySatisfy(point -> assertThat(point.lat()).isLessThan(START.lat() - 0.05));
	}

	@Test
	void prefersNewOrKnownWays() {
		RiddenWays north = RiddenWays.of(allWaysInTheNorth());

		assertThat(search(LoopSearchTest::straight, null, Criteria.Ways.NEW, north).run(LONG, LONG, 1).best().getFirst()
			.riddenShare()).isLessThan(0.1);
		assertThat(search(LoopSearchTest::straight, null, Criteria.Ways.KNOWN, north).run(LONG, LONG, 1).best().getFirst()
			.riddenShare()).isGreaterThan(0.3);
	}

	@Test
	void levelsBetweenKnownAndNewDependOnTheArea() {
		// at most 40 % are new here
		List<Double> ridden = List.of(0.9, 0.7, 0.6);

		assertThat(Newness.of(Criteria.Ways.KNOWN, ridden).share()).isZero();
		assertThat(Newness.of(Criteria.Ways.SOME_NEW, ridden).share()).isCloseTo(0.2, within(0.001));
		assertThat(Newness.of(Criteria.Ways.MANY_NEW, ridden).share()).isCloseTo(0.3, within(0.001));
		assertThat(Newness.of(Criteria.Ways.NEW, ridden).share()).isEqualTo(1);
		assertThat(Newness.of(Criteria.Ways.MANY_NEW, List.of()).cost(null)).isZero();
	}

	@Test
	void avoidsGravelWithRoadBikes() {
		Coordinate other = new Coordinate(8.5, 49);
		double length = Geo.distance(START, other);

		assertThat(costWith(BikeProfile.ROAD_QUIET, other, Surface.COARSE_GRAVEL, length))
			.isGreaterThan(costWith(BikeProfile.ROAD_QUIET, other, Surface.ASPHALT, length))
			.isGreaterThan(costWith(BikeProfile.ROAD_QUIET, other, Surface.UNKNOWN, length));
		assertThat(costWith(BikeProfile.GRAVEL_FAST, other, Surface.COARSE_GRAVEL, length))
			.isEqualTo(costWith(BikeProfile.GRAVEL_FAST, other, Surface.ASPHALT, length));
	}

	private static double costWith(BikeProfile profile, Coordinate other, Surface surface, double length) {
		Criteria criteria = new Criteria(START, profile, new Criteria.Target(15_000, 5_000), null, Criteria.Ways.NEW, List.of());
		return Candidate.of(List.of(
			new RoutingProvider.Leg(List.of(START, other), 0, List.of(new SurfaceSection(surface, 0, length))),
			new RoutingProvider.Leg(List.of(other, new Coordinate(8.45, 49.03), START), 0)), criteria, RiddenWays.of(List.of()))
			.orElseThrow().cost();
	}

	@Test
	void returnsWhatIsFinishedWhenTheTimeIsUp() {
		AtomicInteger requests = new AtomicInteger();
		RoutingProvider slowAfterTwoLoops = (from, to, _) -> {
			if (requests.incrementAndGet() > 8) {
				sleep(5_000);
			}
			return straight(from, to, null);
		};
		long startedAt = System.nanoTime();
		LoopSearch.Result result = search(slowAfterTwoLoops, null, Criteria.Ways.NEW, RiddenWays.of(List.of()))
			.run(Duration.ofMillis(500), Duration.ofMillis(500), 1);

		assertThat(result.calculated()).isEqualTo(2);
		assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(3));
	}

	@Test
	void continuesUntilThereIsAMatch() {
		LoopSearch.Result result = search((from, to, _) -> {
			sleep(100);
			return straight(from, to, null);
		}, null, Criteria.Ways.NEW, RiddenWays.of(List.of())).run(Duration.ofMillis(10), LONG, 1);

		assertThat(result.best().getFirst().fits()).isTrue();
		// far fewer than without a limit
		assertThat(result.calculated()).isLessThan(40);
	}

	@Test
	void returnsTheBestWithoutAMatchAfterTheMaximum() {
		long startedAt = System.nanoTime();
		LoopSearch.Result result = search((from, to, _) -> {
			sleep(20);
			return straight(from, to, null);
		}, new Criteria.Target(5_000, 10), Criteria.Ways.NEW, RiddenWays.of(List.of()))
			.run(Duration.ofMillis(100), Duration.ofMillis(800), 1);

		assertThat(result.best()).isNotEmpty().noneMatch(Candidate::fits);
		assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
			.isBetween(Duration.ofMillis(800), Duration.ofSeconds(3));
	}

	@Test
	void longerRoundTripsGetMoreTime() {
		WegelustProperties.Suggestions limits = new WegelustProperties.Suggestions(Duration.ofSeconds(20),
			Duration.ofSeconds(50), 150, Duration.ofSeconds(30));

		assertThat(limits.timeBudgetFor(30_000)).isEqualTo(Duration.ofSeconds(20));
		assertThat(limits.timeBudgetFor(200_000)).isEqualTo(Duration.ofSeconds(40));
		assertThat(limits.timeBudgetFor(300_000)).isEqualTo(Duration.ofSeconds(50));
	}

	@Test
	void explainsThatNothingWasFinishedInTime() {
		LoopSearch search = search((_, _, _) -> {
			sleep(2_000);
			throw new IllegalStateException();
		}, null, Criteria.Ways.NEW, RiddenWays.of(List.of()));

		assertThatThrownBy(() -> search.run(Duration.ofMillis(50), Duration.ofMillis(100), 1))
			.isInstanceOf(RoutingException.class).hasMessageContaining("keine Runde fertig");
	}

	@Test
	void givesUpWhenNoWayIsFound() {
		LoopSearch search = search((_, _, _) -> {
			throw RoutingException.noRoute("Kein Weg");
		}, null, Criteria.Ways.NEW, RiddenWays.of(List.of()));

		assertThatThrownBy(() -> search.run(LONG, LONG, 1)).isInstanceOf(RoutingException.class).hasMessage("Kein Weg");
	}

	@Test
	void movesWaypointOutOfDeadEnd() {
		Coordinate junction = new Coordinate(8.5, 49);
		Coordinate deadEnd = new Coordinate(8.5, 49.01);
		Coordinate other = new Coordinate(8.5, 48.9);
		Criteria criteria = criteria(null, Criteria.Ways.NEW);

		Candidate candidate = Candidate.of(List.of(
			new RoutingProvider.Leg(List.of(START, junction, deadEnd), 0),
			new RoutingProvider.Leg(List.of(deadEnd, junction, other, START), 0)), criteria, RiddenWays.of(List.of()))
			.orElseThrow();

		assertThat(candidate.waypoints()).containsExactly(START, junction);
		assertThat(candidate.coordinates()).doesNotContain(deadEnd);
		assertThat(candidate.distance())
			.isEqualTo(Geo.length(List.of(START, junction, other, START)));
	}

	@Test
	void leadsMountainBikesToTrails() {
		// a trail of 2 km that only those use who come from its start
		Coordinate top = new Coordinate(8.45, 49.05);
		Coordinate bottom = new Coordinate(8.45, 49.03);
		RoutingProvider.Leg toTrail = new RoutingProvider.Leg(List.of(START, top), 0);
		double trailLength = Geo.distance(top, bottom);
		RoutingProvider.Leg back = new RoutingProvider.Leg(List.of(top, bottom, START), 0, List.of(
			new SurfaceSection(Surface.SOIL, Trail.S2, 0, trailLength),
			new SurfaceSection(Surface.ASPHALT, trailLength, Geo.length(List.of(top, bottom, START)))));
		Criteria forTrails = new Criteria(START, BikeProfile.MTB_MEDIUM, new Criteria.Target(30_000, 30_000), null, Criteria.Ways.NEW, List.of());
		Criteria forRoads = new Criteria(START, BikeProfile.ROAD_QUIET, new Criteria.Target(30_000, 30_000), null, Criteria.Ways.NEW, List.of());

		Candidate candidate = Candidate.of(List.of(toTrail, back), forTrails, RiddenWays.of(List.of())).orElseThrow();
		assertThat(candidate.trailStarts()).containsExactly(top);
		Candidate withoutTrail = Candidate.of(List.of(toTrail, new RoutingProvider.Leg(List.of(top, bottom, START), 0)), forTrails,
			RiddenWays.of(List.of())).orElseThrow();
		assertThat(candidate.cost()).isLessThan(withoutTrail.cost());
		assertThat(Candidate.of(List.of(toTrail, back), forRoads, RiddenWays.of(List.of())).orElseThrow().trailStarts()).isEmpty();
	}

	@Test
	void prefersRoundTripsWithSuppliesOnTheirWay() {
		// only in the north
		LoopSearch.Result result = search(LoopSearchTest::straight, null, Criteria.Ways.NEW, RiddenWays.of(List.of()),
			loop -> isNorthHalfway(loop) ? 0 : 0.5).run(LONG, LONG, 1);

		assertThat(result.best()).hasSize(6).allMatch(LoopSearchTest::isNorthHalfway).allMatch(Candidate::fits);
	}

	private static boolean isNorthHalfway(Candidate loop) {
		return loop.coordinates().get(loop.coordinates().size() / 2).lat() > START.lat();
	}

	private LoopSearch search(RoutingProvider provider, Criteria.Target ascent, Criteria.Ways ways, RiddenWays ridden) {
		return search(provider, ascent, ways, ridden, _ -> 0);
	}

	private LoopSearch search(RoutingProvider provider, Criteria.Target ascent, Criteria.Ways ways, RiddenWays ridden,
							  ToDoubleFunction<Candidate> supplyCost) {
		shutdown();
		routes = new RouteService(provider, 4);
		return new LoopSearch(routes, ridden, criteria(ascent, ways), List.of(), 6, 80, supplyCost, () -> false, new Random(1));
	}

	private static Criteria criteria(Criteria.Target ascent, Criteria.Ways ways) {
		return new Criteria(START, BikeProfile.ROAD_QUIET, new Criteria.Target(60_000, 5_000), ascent, ways, List.of());
	}

	private static RoutingProvider.Leg straight(Coordinate from, Coordinate to, BikeProfile profile) {
		return new RoutingProvider.Leg(line(from, to), 0);
	}

	/** 30 m of ascent for every kilometer south of the start. */
	private static RoutingProvider.Leg hillyInTheSouth(Coordinate from, Coordinate to, BikeProfile profile) {
		List<Coordinate> line = line(from, to);
		double southern = line.stream().filter(point -> point.lat() < START.lat() - 0.05).count() / (double) line.size();
		return new RoutingProvider.Leg(line, southern * Geo.length(line) * 0.03);
	}

	private static List<Coordinate> line(Coordinate from, Coordinate to) {
		List<Coordinate> line = new ArrayList<>();
		for (int i = 0; i <= 100; i++) {
			line.add(i == 100 ? to : new Coordinate(from.lon() + i / 100.0 * (to.lon() - from.lon()),
				from.lat() + i / 100.0 * (to.lat() - from.lat())));
		}
		return line;
	}

	/** Parallel rides, close enough to cover everything north of the start. */
	private static List<List<Coordinate>> allWaysInTheNorth() {
		List<List<Coordinate>> rides = new ArrayList<>();
		for (double lat = 49.005; lat < 49.2; lat += 0.0008) {
			List<Coordinate> ride = new ArrayList<>();
			for (double lon = 8.1; lon < 8.7; lon += 0.005) {
				ride.add(new Coordinate(lon, lat));
			}
			rides.add(ride);
		}
		return rides;
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
