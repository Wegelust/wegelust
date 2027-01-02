package de.wegelust.poi;

import de.wegelust.geo.Area;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class PoiServiceTest {

	/** 50 points to the north, about 1.1 km apart. */
	private static final List<Coordinate> ROUTE =
		IntStream.rangeClosed(0, 50).mapToObj(i -> new Coordinate(8, 49 + i * 0.01)).toList();

	private static final Area AREA = new Area(8, 49, 9, 50);

	private final List<Coordinate> searched = new ArrayList<>();
	private final List<PoiType.Category> searchedCategories = new ArrayList<>();
	/** There is only data to the south of it. */
	private double northernmost = 90;

	@Test
	void sortsAlongTheRoute() {
		PoiService.Result result = service(
			place("far", PoiType.BAKERY, 8.02, 49.2, 0),
			place("second", PoiType.BAKERY, 8.001, 49.4, 0),
			place("first", PoiType.SUPERMARKET, 8.001, 49.1, 0),
			place("not wanted", PoiType.FUEL, 8.001, 49.3, 0)
		).findAlong(ROUTE, EnumSet.of(PoiType.BAKERY, PoiType.SUPERMARKET), 500);

		assertThat(result.pois()).extracting(PoiService.Poi::id).containsExactly("first", "second");
	}

	@Test
	void keepsAreasWithACloseEdge() {
		PoiService.Result result = service(place("cemetery", PoiType.CEMETERY, 8.01, 49.2, 300),
			place("small", PoiType.CEMETERY, 8.01, 49.3, 100))
			.findAlong(ROUTE, EnumSet.allOf(PoiType.class), 500);

		assertThat(result.pois()).extracting(PoiService.Poi::id).containsExactly("cemetery");
	}

	@Test
	void findsTheSameAsComparingEachPlaceWithTheWholeRoute() {
		Random random = new Random(1);
		List<Coordinate> route = IntStream.range(0, 3000)
			.mapToObj(i -> new Coordinate(8 + 0.2 * Math.sin(i * 0.01), 49 + i * 0.0002 + 0.005 * Math.cos(i * 0.1))).toList();
		PoiProvider.Place[] places = IntStream.range(0, 3000).mapToObj(i -> place("node/" + i, PoiType.BAKERY,
			7.7 + 0.6 * random.nextDouble(), 48.9 + 0.8 * random.nextDouble(), i % 5 == 0 ? 400 : 0)).toArray(PoiProvider.Place[]::new);
		double[] distances = Geo.cumulativeDistances(route);
		Map<String, Geo.Projection> expected = new HashMap<>();
		for (PoiProvider.Place place : places) {
			Geo.Projection projection = Geo.project(place.position(), route, distances);
			if (projection.distance() - place.radius() <= 500) {
				expected.put(place.id(), projection);
			}
		}

		List<PoiService.Poi> found = service(places).findAlong(route, EnumSet.of(PoiType.BAKERY), 500).pois();

		assertThat(found).hasSizeGreaterThan(50).isSortedAccordingTo(Comparator.comparingDouble(PoiService.Poi::distanceFromStart));
		assertThat(found.stream().collect(toMap(PoiService.Poi::id, poi -> new Geo.Projection(poi.distanceToRoute(), poi.distanceFromStart()))))
			.isEqualTo(expected);
	}

	@Test
	void longRoutesDoNotTakeLong() {
		List<Coordinate> route = IntStream.range(0, 200_000).mapToObj(i -> new Coordinate(8 + 0.01 * Math.sin(i * 0.01), 40 + i * 0.0001)).toList();
		PoiProvider.Place[] places = IntStream.range(0, 20_000)
			.mapToObj(i -> place("node/" + i, PoiType.BAKERY, 8 + i % 100 * 0.001, 40 + i * 0.001, 0)).toArray(PoiProvider.Place[]::new);

		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> service(places).findAlong(route, EnumSet.of(PoiType.BAKERY), 500));
	}

	@Test
	void tellsWhereThereIsNoData() {
		northernmost = 49.3;
		PoiService.Result result = service().findAlong(ROUTE, EnumSet.allOf(PoiType.class), 500);

		assertThat(result.uncovered()).singleElement().satisfies(part -> {
			assertThat(part.from()).isBetween(33_000.0, 34_000.0);
			assertThat(part.to()).isBetween(55_000.0, 56_000.0);
		});
	}

	@Test
	void findsPlacesNearAPartOfTheRoute() {
		double[] distances = Geo.cumulativeDistances(ROUTE);
		List<PoiService.Poi> found = service(place("before", PoiType.HOTEL, 8, 49.05, 0), place("within", PoiType.HOTEL, 8, 49.2, 0))
			.findNear(new PoiService.RoutePart(ROUTE, distances, 11_000, 33_000), EnumSet.of(PoiType.HOTEL), 500);

		assertThat(found).singleElement().satisfies(poi -> {
			assertThat(poi.id()).isEqualTo("within");
			assertThat(poi.distanceFromStart()).isBetween(22_000.0, 22_500.0);
		});
	}

	@Test
	void searchesOnlyTheNeededCategories() {
		service().findAlong(ROUTE, EnumSet.of(PoiType.HOTEL, PoiType.CAMP_SITE), 500);

		assertThat(searchedCategories).containsExactly(PoiType.Category.LODGING);
	}

	@Test
	void searchesTheWholeRoute() {
		service().findAlong(ROUTE, EnumSet.allOf(PoiType.class), 500);

		assertThat(searched).isEqualTo(ROUTE);
	}

	@Test
	void limitsThePlacesInAnArea() {
		PoiProvider.Place[] places = IntStream.range(0, 1001)
			.mapToObj(i -> place("node/" + i, PoiType.BAKERY, 8, 49, 0)).toArray(PoiProvider.Place[]::new);

		PoiService.AreaResult all = service(Arrays.copyOf(places, 1000)).findIn(AREA, Set.of(PoiType.BAKERY), new Coordinate(8, 49));
		assertThat(all.pois()).hasSize(1000);
		assertThat(all.more()).isFalse();

		PoiService.AreaResult some = service(places).findIn(AREA, Set.of(PoiType.BAKERY), new Coordinate(8, 49));
		assertThat(some.pois()).hasSize(1000);
		assertThat(some.more()).isTrue();
		assertThat(some.listed()).isEqualTo(8);
	}

	@Test
	void theBestPlacesInAnAreaComeFirst() {
		PoiService.AreaResult result = service(campsite("unknown", 49.001, false, false), campsite("tents", 49.004, false, true),
			campsite("certified", 49.5, true, false)).findIn(AREA, Set.of(PoiType.CAMP_SITE), new Coordinate(8, 49));

		assertThat(result.pois()).extracting(PoiService.AreaPoi::id).containsExactly("certified", "tents", "unknown");
		assertThat(result.listed()).isEqualTo(3);
	}

	private static PoiProvider.Place campsite(String id, double lat, boolean bikeFriendly, boolean tents) {
		return new PoiProvider.Place(id, PoiType.CAMP_SITE, null, null, null, bikeFriendly, tents, new Coordinate(8, lat), 0);
	}

	@Test
	void tellsWhetherThereIsDataForAnArea() {
		assertThat(coverage(90)).isEqualTo(PoiService.Coverage.ALL);
		assertThat(coverage(49.5)).isEqualTo(PoiService.Coverage.PART);
		assertThat(coverage(48)).isEqualTo(PoiService.Coverage.NONE);
	}

	private PoiService.Coverage coverage(double northernmost) {
		this.northernmost = northernmost;
		return service().findIn(AREA, Set.of(PoiType.BAKERY), new Coordinate(8, 49)).coverage();
	}

	private PoiService service(PoiProvider.Place... places) {
		return new PoiService(new PoiProvider() {
			@Override
			public List<Place> findNear(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters) {
				searched.addAll(line);
				searchedCategories.addAll(categories);
				return List.of(places);
			}

			@Override
			public List<Place> findIn(Area area, Set<PoiType> types, Coordinate center, int limit) {
				return Stream.of(places).limit(limit).toList();
			}
		}, point -> point.lat() < northernmost);
	}

	private static PoiProvider.Place place(String id, PoiType type, double lon, double lat, double radius) {
		return new PoiProvider.Place(id, type, null, null, null, false, false, new Coordinate(lon, lat), radius);
	}
}
