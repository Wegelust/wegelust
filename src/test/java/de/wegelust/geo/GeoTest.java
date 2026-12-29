package de.wegelust.geo;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class GeoTest {

	@Test
	void measuresDistance() {
		// one degree of latitude
		assertThat(Geo.distance(new Coordinate(8, 49), new Coordinate(8, 50))).isCloseTo(111_195, within(10.0));
	}

	@Test
	void ignoresNoiseWhenSummingAscent() {
		assertThat(Geo.ascent(elevations(100, 102, 100, 102, 100, 102))).isZero();
	}

	@Test
	void sumsAscentOfSeveralClimbs() {
		assertThat(Geo.ascent(elevations(100, 120, 118, 150, 110, 130))).isEqualTo(70);
	}

	@Test
	void ascentStartsAtTheLowestPoint() {
		assertThat(Geo.ascent(elevations(200, 197, 194, 191, 188, 185, 200))).isEqualTo(15);
	}

	@Test
	void ascentIsZeroWithoutElevation() {
		assertThat(Geo.ascent(List.of(new Coordinate(8, 49), new Coordinate(8, 50)))).isZero();
	}

	@Test
	void projectsPointOntoLine() {
		List<Coordinate> line = List.of(new Coordinate(8.0, 49.0), new Coordinate(8.1, 49.0));
		double[] distances = Geo.cumulativeDistances(line);

		Geo.Projection projection = Geo.project(new Coordinate(8.05, 49.001), line, distances);

		assertThat(projection.distance()).isCloseTo(111, within(1.0));
		assertThat(projection.along()).isCloseTo(distances[1] / 2, within(1.0));
	}

	@Test
	void trimsBothEnds() {
		List<Coordinate> line = IntStream.rangeClosed(0, 10).mapToObj(i -> new Coordinate(8, 49 + i * 0.01)).toList();

		assertThat(Geo.trim(line, 2000)).isEqualTo(line.subList(2, 9));
		assertThat(Geo.trim(line, 6000)).isEmpty();
	}

	@Test
	void simplifiesStraightPartsButKeepsCorners() {
		Coordinate start = new Coordinate(8, 49);
		Coordinate corner = new Coordinate(8, 49.02);
		Coordinate end = new Coordinate(8.02, 49.02);

		assertThat(Geo.simplify(List.of(start, new Coordinate(8.00001, 49.01), corner, end), 20))
			.containsExactly(start, corner, end);
	}

	private static List<Coordinate> elevations(double... elevations) {
		return DoubleStream.of(elevations).mapToObj(elevation -> new Coordinate(8, 49, elevation)).toList();
	}
}
