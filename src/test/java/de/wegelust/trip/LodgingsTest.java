package de.wegelust.trip;

import de.wegelust.poi.PoiService.Poi;
import de.wegelust.poi.PoiType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LodgingsTest {

	@Test
	void needsAnAlternativeNearby() {
		Poi lonely = lodging("lonely", 48.0, 0);
		Poi first = lodging("first", 48.5, 0);
		// about 4.4 km away
		Poi second = lodging("second", 48.54, 0);

		assertThat(Lodgings.suitable(List.of(lonely, first, second), 2000)).containsExactly(first, second);
	}

	@Test
	void anAlternativeMayBeFartherAwayFromTheWay() {
		Poi close = lodging("close", 48.5, 100);
		Poi far = lodging("far", 48.52, 4000);

		assertThat(Lodgings.suitable(List.of(close, far), 2000)).containsExactly(close);
	}

	@Test
	void theSameLodgingIsNoAlternativeForItself() {
		Poi building = lodging("Gasthof Linde", 48.5, 0);
		// about 110 m away
		Poi entrance = new Poi("node/9", PoiType.HOTEL, "gasthof linde", null, null, 8, 48.501, false, 0, 48_501);

		assertThat(Lodgings.suitable(List.of(building, entrance), 2000)).isEmpty();
	}

	@Test
	void aFewLodgingsOfATownAreEnough() {
		List<Poi> town = java.util.stream.IntStream.range(0, 20)
			.mapToObj(i -> new Poi("node/" + i, PoiType.HOTEL, "Hotel " + i, null, null, 8 + i * 0.002, 48.5, false, i * 100, 1000))
			.toList();

		assertThat(Lodgings.suitable(town, 2000)).extracting(Poi::name).containsExactly("Hotel 0", "Hotel 1", "Hotel 2");
	}

	private static Poi lodging(String name, double lat, double distanceToRoute) {
		return new Poi("node/" + name, PoiType.HOTEL, name, null, null, 8, lat, false, distanceToRoute, lat * 1000);
	}
}
