package de.wegelust.surface;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Trail;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class SurfaceFinderTest {

	/** 3 km to the north with a point every 100 m. */
	private static final double STEP = 100 / 111_195.0;
	private static final List<Coordinate> LINE = IntStream.rangeClosed(0, 30).mapToObj(i -> new Coordinate(8, 49 + i * STEP)).toList();
	private static final double LENGTH = Geo.length(LINE);

	private RouteService routes;

	@AfterEach
	void tearDown() {
		routes.close();
	}

	@Test
	void joinsTheSurfacesOfAllPieces() throws Exception {
		List<SurfaceSection> sections = find((from, to, _) ->
			leg(List.of(from, to), from.lat() < 49 + 9 * STEP ? Surface.ASPHALT : Surface.SOIL));

		assertThat(sections).extracting(SurfaceSection::surface).containsExactly(Surface.ASPHALT, Surface.SOIL);
		assertThat(sections.getFirst().fromMeters()).isZero();
		assertThat(sections.getFirst().toMeters()).isCloseTo(1000, within(101.0)).isEqualTo(sections.getLast().fromMeters());
		assertThat(sections.getLast().toMeters()).isCloseTo(LENGTH, within(0.01));
	}

	@Test
	void takesShortPiecesWhereTheRouteTakesAnotherWay() throws Exception {
		List<SurfaceSection> sections = find((from, to, _) -> Geo.distance(from, to) < 500 ? leg(List.of(from, to), Surface.SAND)
			: leg(List.of(from, new Coordinate(8.01, (from.lat() + to.lat()) / 2), to), Surface.ASPHALT));

		assertThat(sections).extracting(SurfaceSection::surface).containsExactly(Surface.SAND);
	}

	@Test
	void surfaceIsUnknownWithoutAWayNearby() throws Exception {
		List<SurfaceSection> sections = find((from, to, _) -> {
			if (from.lat() > 49 + 9 * STEP) {
				throw RoutingException.noRoute("Kein Weg");
			}
			return leg(List.of(new Coordinate(8.0002, from.lat()), new Coordinate(8.0002, to.lat())), Surface.GRASS);
		});

		// 0.0002 degrees are 15 m
		assertThat(sections).extracting(SurfaceSection::surface).containsExactly(Surface.GRASS, Surface.UNKNOWN);
	}

	@Test
	void doesNotSplitAPieceThatTakesTooLong() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		List<SurfaceSection> sections = find((_, _, _) -> {
			calls.incrementAndGet();
			return new RoutingProvider.Leg(List.of(), 0);
		});

		assertThat(sections).extracting(SurfaceSection::surface).containsExactly(Surface.UNKNOWN);
		assertThat(calls).hasValueLessThanOrEqualTo(4);
	}

	@Test
	void copesWithLinesWithoutLength() throws Exception {
		routes = new RouteService((from, to, _) -> leg(List.of(from, to), Surface.SAND), 4);
		SurfaceFinder finder = new SurfaceFinder(routes);

		assertThat(finder.find(List.of(), BikeProfile.ROAD_QUIET, 1)).isEmpty();
		assertThat(finder.find(List.of(LINE.getFirst()), BikeProfile.ROAD_QUIET, 1)).isEmpty();
		assertThat(finder.find(List.of(LINE.getFirst(), LINE.getFirst()), BikeProfile.ROAD_QUIET, 1)).isEmpty();
	}

	@Test
	void findsTheDifficultyOfTrails() throws Exception {
		List<SurfaceSection> sections = find((from, to, _) -> new RoutingProvider.Leg(List.of(from, to), 0,
			List.of(new SurfaceSection(Surface.SOIL, Trail.S1, 0, Geo.distance(from, to)))));

		assertThat(sections).extracting(SurfaceSection::trail).containsExactly(Trail.S1);
	}

	private List<SurfaceSection> find(RoutingProvider provider) throws InterruptedException {
		routes = new RouteService(provider, 4);
		return new SurfaceFinder(routes).find(LINE, BikeProfile.ROAD_QUIET, 3);
	}

	private static RoutingProvider.Leg leg(List<Coordinate> line, Surface surface) {
		return new RoutingProvider.Leg(line, 0, List.of(new SurfaceSection(surface, 0, Geo.length(line))));
	}
}
