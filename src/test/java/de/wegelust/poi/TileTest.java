package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TileTest {

	@Test
	void containsTheNeighborsOfAPlaceAtTheEdge() {
		assertThat(Tile.near(List.of(new Coordinate(8.401, 49.001)), 500)).contains(new Tile(56, 490), new Tile(55, 489)).hasSize(4);
	}

	/** Without a limit the poles would be close to everything, and the memory full. */
	@Test
	void isSmallAtThePoles() {
		assertThat(Tile.near(List.of(new Coordinate(0, 90), new Coordinate(0, -90)), 5000)).hasSizeLessThan(20_000);
		assertThat(Tile.near(List.of(new Coordinate(0, 90)), 5000)).hasSizeLessThan(50);
	}
}
