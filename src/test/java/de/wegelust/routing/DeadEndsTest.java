package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.RoutingProvider.Leg;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DeadEndsTest {

	private static final Coordinate START = new Coordinate(8.40, 49);
	private static final Coordinate TURN = new Coordinate(8.41, 49);
	private static final Coordinate POINT = new Coordinate(8.41, 49.01);
	private static final Coordinate END = new Coordinate(8.42, 49);

	@Test
	void keepsTheSurfacesOfWhatRemains() {
		List<Leg> legs = DeadEnds.remove(List.of(
			leg(List.of(START, TURN, POINT), Surface.ASPHALT, Surface.SOIL),
			leg(List.of(POINT, TURN, END), Surface.SOIL, Surface.FINE_GRAVEL)));

		assertThat(legs).extracting(Leg::coordinates).containsExactly(List.of(START, TURN), List.of(TURN, END));
		assertThat(legs).allSatisfy(leg -> {
			assertThat(leg.surfaces()).hasSize(1);
			assertThat(leg.surfaces().getFirst().fromMeters()).isZero();
			assertThat(leg.surfaces().getFirst().toMeters()).isCloseTo(Geo.length(leg.coordinates()), within(0.01));
		});
		assertThat(legs).extracting(leg -> leg.surfaces().getFirst().surface()).containsExactly(Surface.ASPHALT, Surface.FINE_GRAVEL);
	}

	/** A leg of three points with a surface for each of its two parts. */
	private static Leg leg(List<Coordinate> line, Surface first, Surface second) {
		double[] distances = Geo.cumulativeDistances(line);
		return new Leg(line, 0, List.of(new SurfaceSection(first, 0, distances[1]), new SurfaceSection(second, distances[1], distances[2])));
	}
}
