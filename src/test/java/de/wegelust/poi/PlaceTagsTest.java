package de.wegelust.poi;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PlaceTagsTest {

	@Test
	void findsLodgings() {
		assertThat(lodgings("tourism=motel", "tourism=hotel", "tourism=guest_house", "tourism=hostel", "tourism=camp_site"))
			.containsExactly(PoiType.HOTEL, PoiType.HOTEL, PoiType.GUEST_HOUSE, PoiType.HOSTEL, PoiType.CAMP_SITE);
		assertThat(lodgings("tourism=alpine_hut", "amenity=fuel")).containsOnlyNulls();
	}

	@Test
	void campsitesWithoutSpaceForTentsAreLodgingsAsWell() {
		assertThat(lodgings("tourism=camp_site, tents=no", "tourism=camp_site, tents=yes", "tourism=camp_site"))
			.hasSize(3).containsOnly(PoiType.CAMP_SITE);
		assertThat(tags("tourism=camp_site, tents=no").tents()).isFalse();
		assertThat(tags("tourism=camp_site, tents=yes").tents()).isTrue();
		assertThat(tags("tourism=camp_site").tents()).isFalse();
	}

	@Test
	void knowsWhatIsCertifiedForCyclists() {
		assertThat(tags("tourism=hotel, bettundbike=yes").bikeFriendly()).isTrue();
		assertThat(tags("tourism=camp_site, bike_friend=yes").bikeFriendly()).isTrue();
		assertThat(tags("tourism=hotel, bettundbike=no").bikeFriendly()).isFalse();
		assertThat(tags("tourism=hotel").bikeFriendly()).isFalse();
	}

	@Test
	void aPlaceMayBelongToTwoCategories() {
		assertThat(supplies("amenity=fuel, tourism=hotel")).containsExactly(PoiType.FUEL);
		assertThat(lodgings("amenity=fuel, tourism=hotel")).containsExactly(PoiType.HOTEL);
	}

	@Test
	void findsShops() {
		assertThat(supplies("shop=supermarket", "shop=convenience, name=7-Eleven", "shop=bakery", "shop=kiosk"))
			.containsExactly(PoiType.SUPERMARKET, PoiType.CONVENIENCE, PoiType.BAKERY, null);
	}

	@Test
	void findsCafesAndIceCreamParlours() {
		assertThat(supplies("amenity=cafe, name=Café Palaver", "amenity=cafe, cuisine=coffee_shop;cake"))
			.hasSize(2).containsOnly(PoiType.CAFE);
		assertThat(supplies("amenity=ice_cream", "shop=ice_cream", "amenity=cafe, cuisine=coffee_shop; ice_cream"))
			.hasSize(3).containsOnly(PoiType.ICE_CREAM);
		assertThat(supplies("shop=bakery, amenity=cafe", "amenity=restaurant, cuisine=ice_cream")).containsExactly(PoiType.BAKERY, null);
	}

	@Test
	void findsCemeteries() {
		assertThat(supplies("amenity=grave_yard", "landuse=cemetery")).containsExactly(PoiType.CEMETERY, PoiType.CEMETERY);
	}

	@Test
	void findsHutsWithFood() {
		assertThat(supplies("tourism=alpine_hut, name=Purtschellerhaus", "amenity=restaurant, name=Schwaitlalm",
			"amenity=restaurant, name=SKIHÜTTE Schwand", "amenity=cafe, name=Jausenstation Mühlbach"))
			.hasSize(4).containsOnly(PoiType.HUT);
		assertThat(supplies("tourism=wilderness_hut, name=Biwakhütte", "tourism=alpine_hut, access=private",
			"amenity=restaurant, name=Alpenblick", "amenity=restaurant, name=Zur Palm")).containsOnlyNulls();
	}

	@Test
	void findsOnlyWaterThatIsDrinkableForEveryone() {
		assertThat(supplies("amenity=drinking_water", "amenity=fountain, drinking_water=yes", "natural=spring, drinking_water=yes",
			"man_made=water_tap, drinking_water=yes")).hasSize(4).containsOnly(PoiType.DRINKING_WATER);
		assertThat(supplies("amenity=fountain", "amenity=drinking_water, drinking_water=no",
			"amenity=drinking_water, access=customers", "tourism=camp_site, drinking_water=yes")).containsOnlyNulls();
	}

	@Test
	void readsWebsite() {
		assertThat(tags("website=www.motel.example/de; www.motel.example/en").website()).isEqualTo("https://www.motel.example/de");
		assertThat(tags("contact:website=https://pension.example").website()).isEqualTo("https://pension.example");
		assertThat(tags("website=javascript:alert(1)").website()).isNull();
		assertThat(tags("name=Pension").website()).isNull();
	}

	private static List<@Nullable PoiType> supplies(String... places) {
		return Stream.of(places).map(place -> tags(place).type(PoiType.Category.SUPPLY)).toList();
	}

	private static List<@Nullable PoiType> lodgings(String... places) {
		return Stream.of(places).map(place -> tags(place).type(PoiType.Category.LODGING)).toList();
	}

	private static PlaceTags tags(String tags) {
		Map<String, String> map = new HashMap<>();
		for (String tag : tags.split(", ")) {
			String[] parts = tag.split("=", 2);
			map.put(parts[0], parts[1]);
		}
		return new PlaceTags(map);
	}
}
