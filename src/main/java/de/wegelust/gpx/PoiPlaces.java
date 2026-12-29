package de.wegelust.gpx;

import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/** Translates between remembered places and those of GPX files. */
public final class PoiPlaces {

	private static final int MAX_TEXT = 255;
	private static final int MAX_WEBSITE = 500;

	private PoiPlaces() {
	}

	public static GpxPlace toPlace(RememberedPoi poi) {
		String label = label(poi.type());
		String symbol = switch (poi.type()) {
			case SUPERMARKET, CONVENIENCE -> "Shopping Center";
			case BAKERY, HUT -> "Restaurant";
			case FUEL -> "Gas Station";
			// they are of interest because of their water
			case CEMETERY, DRINKING_WATER -> "Drinking Water";
			case HOTEL, GUEST_HOUSE, HOSTEL -> "Lodging";
			case CAMP_SITE -> "Campground";
			case OTHER -> "Flag, Blue";
		};
		return new GpxPlace(poi.name() == null ? label : poi.name(),
			poi.openingHours() == null ? label : label + ", " + poi.openingHours(), symbol, poi.website(),
			new Coordinate(poi.lon(), poi.lat()));
	}

	public static List<RememberedPoi> toPois(List<GpxPlace> places) {
		return IntStream.range(0, places.size()).mapToObj(i -> toPoi("gpx/" + (i + 1), places.get(i))).toList();
	}

	private static RememberedPoi toPoi(String id, GpxPlace place) {
		String description = place.description() == null ? "" : place.description();
		// files of Wegelust start with the type, which is more precise than the symbol
		PoiType described = Arrays.stream(PoiType.values())
			.filter(type -> description.equals(label(type)) || description.startsWith(label(type) + ", "))
			.findFirst()
			.orElse(null);
		PoiType type = described == null ? typeOf(place.symbol()) : described;
		String openingHours = described == null || description.equals(label(described)) ? null
			: description.substring(label(described).length() + 2);
		String name = place.name() == null || place.name().equals(label(type)) ? null : place.name();
		return new RememberedPoi(id, type, shorten(name), shorten(openingHours), website(place.website()),
			place.position().lon(), place.position().lat());
	}

	private static PoiType typeOf(@Nullable String symbol) {
		return switch (symbol == null ? "" : symbol.toLowerCase(Locale.ROOT)) {
			case "shopping center" -> PoiType.SUPERMARKET;
			case "gas station" -> PoiType.FUEL;
			case "drinking water" -> PoiType.DRINKING_WATER;
			case "lodging", "hotel" -> PoiType.HOTEL;
			case "campground" -> PoiType.CAMP_SITE;
			default -> PoiType.OTHER;
		};
	}

	private static String label(PoiType type) {
		return switch (type) {
			case SUPERMARKET -> "Supermarkt";
			case CONVENIENCE -> "Minimarkt";
			case BAKERY -> "Bäckerei";
			case FUEL -> "Tankstelle";
			case CEMETERY -> "Friedhof";
			case HUT -> "Hütte";
			case DRINKING_WATER -> "Trinkwasser";
			case HOTEL -> "Hotel";
			case GUEST_HOUSE -> "Pension";
			case HOSTEL -> "Hostel";
			case CAMP_SITE -> "Campingplatz";
			case OTHER -> "Ort";
		};
	}

	private static @Nullable String shorten(@Nullable String text) {
		return text == null || text.isBlank() ? null : text.substring(0, Math.min(text.length(), MAX_TEXT));
	}

	/** Becomes a link, so nothing but a web address is allowed. */
	private static @Nullable String website(@Nullable String link) {
		return link != null && link.length() <= MAX_WEBSITE && link.matches("(?i)https?://\\S+") ? link : null;
	}
}
