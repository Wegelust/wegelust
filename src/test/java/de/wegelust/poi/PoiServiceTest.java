package de.wegelust.poi;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class PoiServiceTest {

	/** 50 points to the north, about 1.1 km apart. */
	private static final List<Coordinate> ROUTE =
		IntStream.rangeClosed(0, 50).mapToObj(i -> new Coordinate(8, 49 + i * 0.01)).toList();

	private final List<Coordinate> searched = new ArrayList<>();
	private final List<PoiType.Category> searchedCategories = new ArrayList<>();

	@Test
	void sortsAlongTheRouteAndFindsGaps() {
		PoiService.Result result = service(
			place("far", PoiType.BAKERY, 8.02, 49.2, 0),
			place("second", PoiType.BAKERY, 8.001, 49.4, 0),
			place("first", PoiType.SUPERMARKET, 8.001, 49.1, 0),
			place("not wanted", PoiType.FUEL, 8.001, 49.3, 0)
		).findAlong(ROUTE, EnumSet.of(PoiType.BAKERY, PoiType.SUPERMARKET), 500, 20_000);

		assertThat(result.pois()).extracting(PoiService.Poi::id).containsExactly("first", "second");
		assertThat(result.gaps()).singleElement().satisfies(gap -> {
			assertThat(gap.from()).isBetween(11_000.0, 11_300.0);
			assertThat(gap.to()).isBetween(44_300.0, 44_600.0);
		});
	}

	@Test
	void keepsAreasWithACloseEdge() {
		PoiService.Result result = service(place("cemetery", PoiType.CEMETERY, 8.01, 49.2, 300),
			place("small", PoiType.CEMETERY, 8.01, 49.3, 100))
			.findAlong(ROUTE, EnumSet.allOf(PoiType.class), 500, 20_000);

		assertThat(result.pois()).extracting(PoiService.Poi::id).containsExactly("cemetery");
	}

	@Test
	void wholeRouteIsAGapWithoutPois() {
		assertThat(service().findAlong(ROUTE, EnumSet.allOf(PoiType.class), 500, 20_000).gaps()).hasSize(1);
	}

	@Test
	void doesNotSendStartAndEnd() {
		service().findAlong(ROUTE, EnumSet.allOf(PoiType.class), 500, 20_000);

		assertThat(searched).isNotEmpty().doesNotContain(ROUTE.getFirst(), ROUTE.getLast());
	}

	@Test
	void searchesOnlyTheNeededCategories() {
		service().findAlong(ROUTE, EnumSet.of(PoiType.HOTEL, PoiType.CAMP_SITE), 500, 20_000);

		assertThat(searchedCategories).containsExactly(PoiType.Category.LODGING);
	}

	@Test
	void doesNotSearchShortRoutes() {
		assertThat(service().findAlong(ROUTE.subList(0, 2), EnumSet.allOf(PoiType.class), 500, 20_000).tooShort()).isTrue();
		assertThat(searched).isEmpty();
	}

	private PoiService service(PoiProvider.Place... places) {
		return new PoiService((line, categories, _) -> {
			searched.addAll(line);
			searchedCategories.addAll(categories);
			return List.of(places);
		}, new WegelustProperties(null, null, null, new WegelustProperties.Overpass(URI.create("http://localhost"), 1000), null, null));
	}

	private static PoiProvider.Place place(String id, PoiType type, double lon, double lat, double radius) {
		return new PoiProvider.Place(id, type, null, null, null, new Coordinate(lon, lat), radius);
	}
}
