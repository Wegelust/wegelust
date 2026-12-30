package de.wegelust.supply;

import de.wegelust.poi.PoiService.Poi;
import de.wegelust.poi.PoiType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class SupplyStopsTest {

	private static final double DISTANCE = 100_000;

	@Test
	void choosesOnePlaceInTheMiddle() {
		assertThat(choose(null, true, poi(20_000, 0), poi(42_000, 0), poi(52_000, 100), poi(80_000, 0)))
			.containsExactly(52_000.0);
		assertThat(choose(null, true, poi(20_000, 0), poi(80_000, 0))).isEmpty();
	}

	@Test
	void choosesAsFewPlacesAsNecessary() {
		Poi[] everywhere = IntStream.range(1, 100).mapToObj(i -> poi(i * 1000, i % 7 * 50)).toArray(Poi[]::new);

		List<Double> stops = choose(40_000, false, everywhere);

		assertThat(stops).hasSizeBetween(2, 4);
		assertGapsAtMost(40_000, stops);
	}

	@Test
	void combinesTheMiddleWithRegularPlaces() {
		Poi[] everywhere = IntStream.range(1, 100).mapToObj(i -> poi(i * 1000, 0)).toArray(Poi[]::new);

		List<Double> stops = choose(30_000, true, everywhere);

		assertThat(stops).contains(50_000.0).isSorted();
		assertGapsAtMost(30_000, stops);
	}

	@Test
	void continuesAfterAGapThatIsTooLong() {
		assertThat(choose(20_000, false, poi(50_000, 0), poi(68_000, 0), poi(85_000, 0)))
			.containsExactly(50_000.0, 68_000.0, 85_000.0);
	}

	@Test
	void findsAnAlternativeForEachStop() {
		Poi middle = poi(50_000, 0);
		Supply halfway = new Supply(Set.of(PoiType.BAKERY), 500, null, true);

		// closer to the stop, but far from the route
		assertThat(alternatives(halfway, List.of(middle), middle, poi(50_100, 450), poi(50_500, 100))).containsExactly(50_500.0);
		// one that still is in the middle comes first
		assertThat(alternatives(halfway, List.of(poi(59_000, 0)), poi(41_000, 0), poi(59_000, 0), poi(61_000, 0))).containsExactly(41_000.0);
		assertThat(alternatives(halfway, List.of(middle), poi(10_000, 0), middle)).containsExactly(10_000.0);
		assertThat(alternatives(halfway, List.of(middle), middle)).isEmpty();
	}

	@Test
	void doesNotReplaceFoodByWater() {
		Supply halfway = new Supply(Set.of(PoiType.BAKERY, PoiType.CEMETERY), 500, null, true);
		Poi bakery = poi(50_000, 0);
		Poi cemetery = new Poi("node/1", PoiType.CEMETERY, null, null, null, 8, 49, false, 0, 50_100);

		assertThat(alternatives(halfway, List.of(bakery), bakery, cemetery, poi(55_000, 0))).containsExactly(55_000.0);
		assertThat(alternatives(halfway, List.of(cemetery), bakery, cemetery, poi(55_000, 0))).containsExactly(50_000.0);
	}

	@Test
	void alternativesKeepTheGapsAcceptable() {
		Supply regular = new Supply(Set.of(PoiType.BAKERY), 500, 40_000, false);
		List<Poi> stops = List.of(poi(38_000, 0), poi(70_000, 0));

		assertThat(alternatives(regular, stops, poi(33_000, 0), stops.get(0), poi(41_000, 0), poi(69_000, 0), stops.get(1)))
			.containsExactly(33_000.0, 69_000.0);
	}

	private static List<Double> alternatives(Supply supply, List<Poi> stops, Poi... pois) {
		return SupplyStops.findAlternatives(List.of(pois), stops, DISTANCE, supply).stream().map(Poi::distanceFromStart).toList();
	}

	private static void assertGapsAtMost(double maxGap, List<Double> stops) {
		double previous = 0;
		for (double stop : stops) {
			assertThat(stop - previous).isLessThanOrEqualTo(maxGap);
			previous = stop;
		}
		assertThat(DISTANCE - previous).isLessThanOrEqualTo(maxGap);
	}

	private static List<Double> choose(Integer maxGapMeters, boolean halfway, Poi... pois) {
		Supply supply = new Supply(Set.of(PoiType.BAKERY), 500, maxGapMeters, halfway);
		return SupplyStops.choose(List.of(pois), DISTANCE, supply).stream().map(Poi::distanceFromStart).toList();
	}

	private static Poi poi(double distanceFromStart, double distanceToRoute) {
		return new Poi("node/" + distanceFromStart, PoiType.BAKERY, null, null, null, 8, 49, false, distanceToRoute, distanceFromStart);
	}
}
