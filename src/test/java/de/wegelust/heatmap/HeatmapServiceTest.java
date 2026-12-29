package de.wegelust.heatmap;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class HeatmapServiceTest {

	/** About 3.6 km to the east with a point every 73 m. */
	private static final List<Coordinate> RIDE =
		IntStream.rangeClosed(0, 50).mapToObj(i -> new Coordinate(8 + i * 0.001, 49.0001)).toList();

	@Test
	void singleRideIsLevelOne() {
		assertThat(HeatmapService.calculate(List.of(RIDE))).singleElement().satisfies(section -> {
			assertThat(section.level()).isEqualTo(1);
			assertThat(Geo.length(section.coordinates())).isCloseTo(Geo.length(RIDE), within(1.0));
		});
	}

	@Test
	void countsRidesWithSlightlyDifferentPositionsTogether() {
		List<Coordinate> shifted = RIDE.stream().map(point -> new Coordinate(point.lon(), point.lat() + 0.0001)).toList();

		assertThat(HeatmapService.calculate(List.of(RIDE, shifted, RIDE)))
			.isNotEmpty()
			.allSatisfy(section -> assertThat(section.level()).isEqualTo(3));
	}

	@Test
	void splitsWhereOnlyOneRideContinues() {
		List<Coordinate> half = RIDE.subList(0, 25);

		assertThat(HeatmapService.calculate(List.of(RIDE, half)))
			.extracting(HeatmapService.Section::level).containsExactly(2, 1);
	}

	@Test
	void doesNotConnectPauses() {
		List<Coordinate> ride = List.of(new Coordinate(8, 49), new Coordinate(8, 49.005),
			new Coordinate(8, 49.1), new Coordinate(8, 49.105));

		assertThat(HeatmapService.calculate(List.of(ride))).hasSize(2);
	}

	@Test
	void isEmptyWithoutRides() {
		assertThat(HeatmapService.calculate(List.of())).isEmpty();
	}
}
