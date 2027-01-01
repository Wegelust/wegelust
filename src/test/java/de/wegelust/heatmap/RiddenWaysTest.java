package de.wegelust.heatmap;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class RiddenWaysTest {

	private static final Coordinate PLACE = new Coordinate(8.4, 49);

	@Test
	void findsPlacesWithoutKnownWaysNearby() {
		RiddenWays ridden = RiddenWays.of(List.of(List.of(new Coordinate(8.39, 49), new Coordinate(8.395, 49), new Coordinate(8.4, 49),
			new Coordinate(8.405, 49), new Coordinate(8.41, 49))));

		Coordinate found = ridden.leastKnownNear(PLACE, 3_000, new Random(1));

		assertThat(Geo.distance(PLACE, found)).isBetween(400.0, 3_000.0);
		assertThat(ridden.leastKnownNear(found, 3_000, new Random(1))).isEqualTo(found);
	}
}
