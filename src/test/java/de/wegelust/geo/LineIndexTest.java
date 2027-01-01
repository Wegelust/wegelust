package de.wegelust.geo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class LineIndexTest {

	private final Random random = new Random(1);

	/** The same position, not only almost the same. */
	@ParameterizedTest
	@ValueSource(ints = {2, 3, 16, 17, 18, 33, 100, 1000, 5000})
	void findsTheSameAsLookingAtTheWholeLine(int size) {
		List<Coordinate> winding = winding(size);
		List<Coordinate> jumping = IntStream.range(0, size).mapToObj(_ -> somewhere()).toList();
		// everything is passed twice, so there are two closest positions
		List<Coordinate> andBack = new ArrayList<>(winding);
		andBack.addAll(winding.reversed());
		for (List<Coordinate> line : List.of(winding, jumping, andBack)) {
			double[] distances = Geo.cumulativeDistances(line);
			LineIndex index = new LineIndex(line, distances);
			for (int i = 0; i < 300; i++) {
				Coordinate point = i % 10 == 0 ? line.get(random.nextInt(line.size())) : somewhere();
				Geo.Projection expected = Geo.project(point, line, distances);
				assertThat(index.project(point, Double.MAX_VALUE)).isEqualTo(expected);
				assertThat(index.project(point, expected.distance())).isEqualTo(expected);
				if (expected.distance() > 0) {
					assertThat(index.project(point, Math.nextDown(expected.distance()))).isNull();
				}
			}
		}
	}

	@Test
	void nothingIsCloseToASinglePoint() {
		assertThat(new LineIndex(List.of(), new double[0]).project(somewhere(), 1000)).isNull();
		assertThat(new LineIndex(List.of(new Coordinate(8, 49)), new double[1]).project(new Coordinate(8, 49), 1000)).isNull();
	}

	/** Looking at the whole line for every point would take minutes. */
	@Test
	void isFastForLongLines() {
		List<Coordinate> line = winding(200_000);
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
			LineIndex index = new LineIndex(line, Geo.cumulativeDistances(line));
			for (int i = 0; i < 100_000; i++) {
				index.project(somewhere(), 5000);
			}
		});
	}

	private Coordinate somewhere() {
		return new Coordinate(8 + random.nextDouble(), 49 + random.nextDouble());
	}

	private List<Coordinate> winding(int size) {
		List<Coordinate> line = new ArrayList<>(List.of(new Coordinate(8.5, 49.5)));
		double angle = 0;
		while (line.size() < size) {
			angle += random.nextGaussian() * 0.3;
			line.add(Geo.move(line.getLast(), 30, angle));
		}
		return line;
	}
}
