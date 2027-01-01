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
	void choosesAsFewPlacesAsNecessary() {
		Poi[] everywhere = IntStream.range(1, 100).mapToObj(i -> poi(i * 1000, i % 7 * 50)).toArray(Poi[]::new);

		List<Double> stops = choose(40_000, everywhere);

		assertThat(stops).hasSizeBetween(2, 4);
		assertGapsAtMost(40_000, stops);
	}


	@Test
	void continuesAfterAGapThatIsTooLong() {
		assertThat(choose(20_000, poi(50_000, 0), poi(68_000, 0), poi(85_000, 0)))
			.containsExactly(50_000.0, 68_000.0, 85_000.0);
	}




	@Test
	void prefersPlacesThatSuitCyclistsUnlessTheyAreMuchFartherAway() {
		assertThat(choose(60_000, poi(50_000, 100), certified(51_000, 300))).containsExactly(51_000.0);
		assertThat(choose(60_000, poi(50_000, 100), certified(51_000, 400))).containsExactly(50_000.0);
	}

	private static Poi certified(double distanceFromStart, double distanceToRoute) {
		return new Poi("node/" + distanceFromStart, PoiType.BAKERY, null, null, null, true, false, 8, 49, false, distanceToRoute, distanceFromStart);
	}

	private static void assertGapsAtMost(double maxGap, List<Double> stops) {
		double previous = 0;
		for (double stop : stops) {
			assertThat(stop - previous).isLessThanOrEqualTo(maxGap);
			previous = stop;
		}
		assertThat(DISTANCE - previous).isLessThanOrEqualTo(maxGap);
	}

	private static List<Double> choose(int maxGapMeters, Poi... pois) {
		Supply supply = new Supply(Set.of(PoiType.BAKERY), 500, maxGapMeters);
		return SupplyStops.choose(List.of(pois), DISTANCE, supply).stream().map(Poi::distanceFromStart).toList();
	}

	private static Poi poi(double distanceFromStart, double distanceToRoute) {
		return new Poi("node/" + distanceFromStart, PoiType.BAKERY, null, null, null, false, false, 8, 49, false, distanceToRoute, distanceFromStart);
	}
}
