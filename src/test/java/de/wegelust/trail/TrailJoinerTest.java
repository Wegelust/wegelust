package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TrailJoinerTest {

	private static final Coordinate A = new Coordinate(8.40, 49);
	private static final Coordinate B = new Coordinate(8.41, 49);
	private static final Coordinate C = new Coordinate(8.42, 49);
	private static final Coordinate NORTH = new Coordinate(8.41, 49.01);

	@Test
	void joinsWaysThatGoStraightOn() {
		assertThat(TrailJoiner.join(List.of(way(1, null, false, A, B), way(2, null, false, C, B), way(3, null, false, B, NORTH))))
			.extracting(TrailRun::line).containsExactlyInAnyOrder(List.of(A, B, C), List.of(B, NORTH));
	}

	@Test
	void theNameIsMoreImportantThanTheDirection() {
		assertThat(TrailJoiner.join(List.of(way(1, "Flow", false, A, B), way(2, null, false, B, C), way(3, "Flow", false, B, NORTH))))
			.extracting(TrailRun::line).containsExactlyInAnyOrder(List.of(A, B, NORTH), List.of(B, C));
	}

	@Test
	void keepsTheDirectionOfOnewayTrails() {
		assertThat(TrailJoiner.join(List.of(way(1, null, false, B, A), way(2, null, true, B, C))))
			.singleElement().satisfies(run -> {
				assertThat(run.line()).containsExactly(A, B, C);
				assertThat(run.oneway()).isTrue();
			});
		assertThat(TrailJoiner.join(List.of(way(1, null, true, A, B), way(2, null, true, C, B)))).hasSize(2);
	}

	private static TrailWay way(long id, String name, boolean oneway, Coordinate... line) {
		return new TrailWay(id, name, 1, oneway, false, List.of(line));
	}
}
