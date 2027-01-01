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
		Poi entrance = new Poi("node/9", PoiType.HOTEL, "gasthof linde", null, null, false, false, 8, 48.501, false, 0, 48_501);

		assertThat(Lodgings.suitable(List.of(building, entrance), 2000)).isEmpty();
	}

	@Test
	void aFewLodgingsOfATownAreEnough() {
		List<Poi> town = java.util.stream.IntStream.range(0, 20)
			.mapToObj(i -> new Poi("node/" + i, PoiType.HOTEL, "Hotel " + i, null, null, false, false, 8 + i * 0.002, 48.5, false, i * 100, 1000))
			.toList();

		assertThat(Lodgings.suitable(town, 2000)).extracting(Poi::name).containsExactly("Hotel 0", "Hotel 1", "Hotel 2");
	}

	@Test
	void oneThatSuitsCyclistsIsAlwaysAmongThem() {
		List<Poi> town = List.of(inTown("a", PoiType.HOTEL, false, false, 100), inTown("b", PoiType.HOTEL, false, false, 200),
			inTown("c", PoiType.HOTEL, false, false, 300), inTown("certified", PoiType.HOTEL, true, false, 1900));

		assertThat(Lodgings.suitable(town, 2000)).extracting(Poi::name).containsExactlyInAnyOrder("certified", "a", "b");
		assertThat(Lodgings.suitable(town, 1000)).extracting(Poi::name).containsExactlyInAnyOrder("a", "b", "c");
	}

	@Test
	void prefersCampsitesWithSpaceForTents() {
		List<Poi> town = List.of(inTown("unknown", PoiType.CAMP_SITE, false, false, 100), inTown("a", PoiType.CAMP_SITE, false, true, 200),
			inTown("b", PoiType.CAMP_SITE, false, true, 300), inTown("c", PoiType.CAMP_SITE, false, true, 400));

		assertThat(Lodgings.suitable(town, 2000)).extracting(Poi::name).containsExactlyInAnyOrder("a", "b", "c");
	}

	/** Each of them about 150 m apart for every 100 m to the way. */
	private static Poi inTown(String name, PoiType type, boolean bikeFriendly, boolean tents, double distanceToRoute) {
		return new Poi("node/" + name, type, name, null, null, bikeFriendly, tents, 8 + distanceToRoute * 0.00002, 48.5, false,
			distanceToRoute, 1000);
	}

	private static Poi lodging(String name, double lat, double distanceToRoute) {
		return new Poi("node/" + name, PoiType.HOTEL, name, null, null, false, false, 8, lat, false, distanceToRoute, lat * 1000);
	}
}
