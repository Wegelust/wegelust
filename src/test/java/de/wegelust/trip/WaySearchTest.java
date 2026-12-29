package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class WaySearchTest {

	private static final Coordinate START = new Coordinate(8, 49);
	private static final Coordinate DESTINATION = new Coordinate(11, 49);
	private static final Duration LONG = Duration.ofSeconds(30);

	private RouteService routes;

	@AfterEach
	void shutdown() {
		routes.close();
	}

	@Test
	void findsTheStraightWayAndOthersNextToIt() {
		List<Way> ways = search((from, to, _) -> new RoutingProvider.Leg(line(from, to), 0)).run(LONG);

		assertThat(ways.getFirst().distance()).isCloseTo(Geo.distance(START, DESTINATION), within(1000.0));
		assertThat(ways).hasSizeGreaterThan(5).allSatisfy(way -> {
			assertThat(way.line().getFirst()).isEqualTo(START);
			assertThat(way.line().getLast()).isEqualTo(DESTINATION);
		});
		assertThat(ways.getFirst().similarity(ways.stream().max(Comparator.comparingDouble(Way::distance)).orElseThrow()))
			.isLessThan(0.5);
	}

	@Test
	void findsAWayAroundTheHills() {
		// 20 m of ascent for each kilometer close to the straight line and south of it
		List<Way> ways = search((from, to, _) -> {
			List<Coordinate> line = line(from, to);
			double hilly = line.stream().filter(point -> point.lat() < 49.2).count() / (double) line.size();
			return new RoutingProvider.Leg(line, hilly * Geo.length(line) * 0.02);
		}).run(LONG);

		Way shortest = ways.stream().min(Comparator.comparingDouble(Way::distance)).orElseThrow();
		Way flattest = ways.stream().min(Comparator.comparingDouble(Way::ascent)).orElseThrow();
		assertThat(flattest.ascent()).isLessThan(shortest.ascent() * 0.6);
		assertThat(flattest.line()).anySatisfy(point -> assertThat(point.lat()).isGreaterThan(49.2));
	}

	@Test
	void findsAWayOverTheHills() {
		// only north of the straight line it is hilly
		List<Way> ways = search((from, to, _) -> {
			List<Coordinate> line = line(from, to);
			double hilly = line.stream().filter(point -> point.lat() > 49.1).count() / (double) line.size();
			return new RoutingProvider.Leg(line, hilly * Geo.length(line) * 0.02);
		}).run(LONG);

		Way shortest = ways.stream().min(Comparator.comparingDouble(Way::distance)).orElseThrow();
		Way hilliest = ways.stream().max(Comparator.comparingDouble(Way::ascent)).orElseThrow();
		assertThat(shortest.ascent()).isLessThan(500);
		assertThat(hilliest.ascent()).isGreaterThan(2500);
		assertThat(hilliest.distance()).isLessThan(shortest.distance() * 1.6);
	}

	@Test
	void findsOtherWaysEachTime() {
		RoutingProvider provider = (from, to, _) -> new RoutingProvider.Leg(line(from, to), 0);
		List<Way> first = search(provider, 1).run(LONG);
		routes.close();
		List<Way> second = search(provider, 2).run(LONG);

		assertThat(second.getFirst().distance()).isCloseTo(first.getFirst().distance(), within(1000.0));
		assertThat(second).anySatisfy(way -> assertThat(first).allSatisfy(other ->
			assertThat(way.similarity(other)).isLessThan(0.8)));
	}

	@Test
	void continuesWithoutPointsThatCannotBeReached() {
		// a lake in the middle of the straight line
		List<Way> ways = search((from, to, _) -> {
			if (Geo.distance(to, new Coordinate(9.5, 49)) < 15_000 || Geo.distance(from, new Coordinate(9.5, 49)) < 15_000) {
				throw RoutingException.noRoute("See");
			}
			return new RoutingProvider.Leg(line(from, to), 0);
		}).run(LONG);

		assertThat(ways).isNotEmpty();
	}

	@Test
	void doesNotLeadToIsolatedPlaces() {
		// in the middle of the straight line, a route to it would take until the time is up
		Set<Coordinate> targets = ConcurrentHashMap.newKeySet();
		List<Way> ways = search((from, to, _) -> {
			if (Geo.distance(from, new Coordinate(9.5, 49)) < 30_000) {
				throw RoutingException.noRoute("Insel");
			}
			targets.add(to);
			return new RoutingProvider.Leg(line(from, to), 0);
		}).run(LONG);

		assertThat(ways).isNotEmpty();
		assertThat(targets).noneMatch(target -> Geo.distance(target, new Coordinate(9.5, 49)) < 30_000);
	}

	@Test
	void usesWhatIsFinishedWhenTheTimeIsUp() {
		long startedAt = System.nanoTime();
		List<Way> ways = search((from, to, _) -> {
			sleep(20);
			return new RoutingProvider.Leg(line(from, to), 0);
		}).run(Duration.ofMillis(500));

		assertThat(ways).isNotEmpty();
		assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(2));
	}

	@Test
	void explainsWhyThereIsNoWay() {
		assertThatThrownBy(() -> search((_, _, _) -> {
			throw RoutingException.noRoute("Kein Weg");
		}).run(LONG)).isInstanceOf(RoutingException.class).hasMessage("Kein Weg");
		shutdown();
		assertThatThrownBy(() -> search((_, _, _) -> {
			throw RoutingException.unavailable("Aus", null);
		}).run(LONG)).isInstanceOf(RoutingException.class).hasMessage("Aus");
	}

	@Test
	void canBeCancelled() {
		routes = new RouteService((from, to, _) -> new RoutingProvider.Leg(line(from, to), 0), 4);
		WaySearch search = new WaySearch(routes, BikeProfile.ROAD_QUIET, START, DESTINATION, 350_000, 4, () -> true, _ -> {
		}, new Random(1));

		assertThatThrownBy(() -> search.run(LONG)).isInstanceOf(CancellationException.class);
	}

	private WaySearch search(RoutingProvider provider) {
		return search(provider, 1);
	}

	private WaySearch search(RoutingProvider provider, long seed) {
		routes = new RouteService(provider, 4);
		return new WaySearch(routes, BikeProfile.ROAD_QUIET, START, DESTINATION, 350_000, 4, () -> false, _ -> {
		}, new Random(seed));
	}

	private static List<Coordinate> line(Coordinate from, Coordinate to) {
		List<Coordinate> line = new ArrayList<>(List.of(from));
		for (int i = 1; i < 50; i++) {
			line.add(new Coordinate(from.lon() + i / 50.0 * (to.lon() - from.lon()), from.lat() + i / 50.0 * (to.lat() - from.lat())));
		}
		line.add(to);
		return line;
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
