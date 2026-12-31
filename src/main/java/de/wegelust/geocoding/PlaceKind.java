package de.wegelust.geocoding;

import de.wegelust.geocoding.PhotonClient.Hit;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/** What users read about the tags of OpenStreetMap. */
final class PlaceKind {

	private static final Map<String, String> BY_TAG = Map.ofEntries(
		Map.entry("railway=station", "Bahnhof"), Map.entry("railway=halt", "Bahnhof"), Map.entry("building=train_station", "Bahnhof"),
		Map.entry("public_transport=station", "Bahnhof"), Map.entry("building=railway_station", "Bahnhof"),
		Map.entry("place=square", "Platz"), Map.entry("place=postcode", "Postleitzahl"), Map.entry("place=island", "Insel"),
		Map.entry("place=suburb", "Stadtteil"), Map.entry("place=quarter", "Stadtteil"), Map.entry("place=neighbourhood", "Stadtteil"),
		Map.entry("place=city", "Stadt"), Map.entry("place=town", "Stadt"), Map.entry("place=village", "Ort"),
		Map.entry("place=municipality", "Gemeinde"), Map.entry("place=hamlet", "Weiler"), Map.entry("place=farm", "Hof"),
		Map.entry("natural=peak", "Berg"), Map.entry("natural=volcano", "Berg"), Map.entry("natural=spring", "Quelle"),
		Map.entry("natural=water", "See"), Map.entry("water=lake", "See"), Map.entry("natural=saddle", "Pass"),
		Map.entry("mountain_pass=yes", "Pass"), Map.entry("natural=cave_entrance", "Höhle"), Map.entry("natural=beach", "Strand"),
		Map.entry("waterway=waterfall", "Wasserfall"), Map.entry("waterway=dam", "Staudamm"),
		Map.entry("tourism=viewpoint", "Aussichtspunkt"), Map.entry("tourism=museum", "Museum"), Map.entry("tourism=zoo", "Zoo"),
		Map.entry("tourism=attraction", "Sehenswürdigkeit"), Map.entry("tourism=hotel", "Hotel"),
		Map.entry("tourism=guest_house", "Pension"), Map.entry("tourism=hostel", "Hostel"),
		Map.entry("tourism=camp_site", "Campingplatz"), Map.entry("tourism=alpine_hut", "Hütte"),
		Map.entry("historic=castle", "Schloss oder Burg"), Map.entry("historic=ruins", "Ruine"), Map.entry("historic=monument", "Denkmal"),
		Map.entry("man_made=tower", "Turm"), Map.entry("leisure=park", "Park"), Map.entry("leisure=nature_reserve", "Naturschutzgebiet"),
		Map.entry("leisure=water_park", "Schwimmbad"), Map.entry("leisure=swimming_pool", "Schwimmbad"),
		Map.entry("leisure=sports_centre", "Sportanlage"), Map.entry("leisure=stadium", "Stadion"),
		Map.entry("amenity=cafe", "Café"), Map.entry("amenity=restaurant", "Restaurant"), Map.entry("amenity=fast_food", "Imbiss"),
		Map.entry("amenity=biergarten", "Biergarten"), Map.entry("amenity=pub", "Kneipe"), Map.entry("amenity=ice_cream", "Eisdiele"),
		Map.entry("amenity=fuel", "Tankstelle"), Map.entry("amenity=hospital", "Krankenhaus"), Map.entry("amenity=pharmacy", "Apotheke"),
		Map.entry("amenity=school", "Schule"), Map.entry("amenity=university", "Universität"), Map.entry("amenity=townhall", "Rathaus"),
		Map.entry("amenity=place_of_worship", "Kirche oder Gebetshaus"), Map.entry("amenity=ferry_terminal", "Fähre"),
		Map.entry("amenity=drinking_water", "Trinkwasser"), Map.entry("aeroway=aerodrome", "Flugplatz"),
		Map.entry("shop=bakery", "Bäckerei"), Map.entry("shop=supermarket", "Supermarkt"), Map.entry("shop=bicycle", "Fahrradladen"));

	private static final Map<String, String> BY_LAYER = Map.of("street", "Straße", "city", "Ort", "district", "Ortsteil");

	private PlaceKind() {
	}

	/** Null if there is no word for it that helps to choose. */
	static @Nullable String of(Hit hit) {
		String byTag = BY_TAG.get(hit.key() + "=" + hit.value());
		return byTag != null || hit.layer() == null ? byTag : BY_LAYER.get(hit.layer());
	}
}
