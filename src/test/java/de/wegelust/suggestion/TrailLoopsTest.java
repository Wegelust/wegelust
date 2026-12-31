package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Trail;
import de.wegelust.trail.TrailRun;
import de.wegelust.trail.TrailWay;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** On a hill in the east of the start several parallel trails lead down to the south. */
class TrailLoopsTest {

	private static final Coordinate START = new Coordinate(8.4, 49);
	private static final Duration LONG = Duration.ofSeconds(30);

	private final RouteService routes = new RouteService((from, to, _) -> leg(from, to), 4);

	@AfterEach
	void shutdown() {
		routes.close();
	}

	@Test
	void leadsDownSeveralTrailsOfTheHill() {
		LoopSearch.Result result = search(30_000, trails());

		assertThat(result.withTrails()).isTrue();
		assertThat(result.best()).isNotEmpty();
		Candidate best = result.best().getFirst();
		assertThat(best.fits()).isTrue();
		assertThat(trails().stream().filter(trail -> leadsDown(best, trail)).count()).isGreaterThanOrEqualTo(3);
	}

	@Test
	void ridesTrailsDownEvenIfTheirLineLeadsUp() {
		List<TrailRun> reversed = trails().stream().map(trail -> run(trail.line().reversed())).toList();
		Candidate best = search(30_000, reversed).best().getFirst();
		assertThat(trails().stream().filter(trail -> leadsDown(best, trail)).count()).isGreaterThanOrEqualTo(3);
	}

	@Test
	void reachesTheLengthWithASingleTrail() {
		LoopSearch.Result result = search(60_000, trails().subList(0, 1));
		assertThat(result.best().getFirst().fits()).isTrue();
	}

	@Test
	void anyRoundTripWillDoIfAllTrailsAreTooFarAway() {
		LoopSearch.Result result = search(6_000, trails());
		assertThat(result.best().getFirst().fits()).isTrue();
		assertThat(result.withTrails()).isFalse();
	}

	private LoopSearch.Result search(double distance, List<TrailRun> trails) {
		Criteria criteria = new Criteria(START, BikeProfile.MTB_MEDIUM, new Criteria.Target(distance, 5_000), null, Criteria.Ways.ANY, List.of());
		return new LoopSearch(routes, RiddenWays.of(List.of()), criteria, trails, 6, 60, _ -> 0, () -> false, new Random(1)).run(LONG, LONG, 1);
	}

	private static boolean leadsDown(Candidate candidate, TrailRun trail) {
		int top = position(candidate.coordinates(), trail.line().getFirst());
		int bottom = position(candidate.coordinates(), trail.line().getLast());
		return top != -1 && bottom > top;
	}

	private static int position(List<Coordinate> line, Coordinate place) {
		for (int i = 0; i < line.size(); i++) {
			if (Geo.distance(line.get(i), place) < 1) {
				return i;
			}
		}
		return -1;
	}

	private static List<TrailRun> trails() {
		List<TrailRun> trails = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			double lon = 8.45 + i * 0.004;
			trails.add(run(List.of(new Coordinate(lon, 49.02), new Coordinate(lon, 49.01), new Coordinate(lon, 49.005))));
		}
		return trails;
	}

	private static TrailRun run(List<Coordinate> line) {
		return new TrailRun(List.of(new TrailWay(1, null, 2, false, false, line)), line, Geo.length(line));
	}

	/** Straight on, higher in the north, and on a trail wherever one leads exactly there. */
	private static Leg leg(Coordinate from, Coordinate to) {
		List<Coordinate> line = new ArrayList<>();
		for (int i = 0; i <= 50; i++) {
			double part = i / 50.0;
			line.add(new Coordinate(from.lon() + part * (to.lon() - from.lon()), from.lat() + part * (to.lat() - from.lat()),
				(from.lat() + part * (to.lat() - from.lat()) - 48) * 10_000));
		}
		boolean trail = trails().stream().anyMatch(run -> run.line().stream().filter(point ->
			Geo.distance(point, from) < 1 || Geo.distance(point, to) < 1).count() == 2);
		return new Leg(line, 0, List.of(new SurfaceSection(Surface.SOIL, trail ? Trail.S2 : null, 0, Geo.length(line))));
	}
}
