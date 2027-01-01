package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import de.wegelust.track.TrackPlace;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/** Translates between remembered places and those of GPX files. */
public final class PoiPlaces {

	private static final int MAX_TEXT = 255;
	private static final int MAX_WEBSITE = 500;
	private static final String OLD_OTHER = "Ort";

	private PoiPlaces() {
	}

	public static TrackPlace toPlace(RememberedPoi poi) {
		String label = label(poi.type());
		return new TrackPlace(poi.name() == null ? label : poi.name(),
			poi.openingHours() == null ? label : label + ", " + poi.openingHours(), symbolOf(poi.type()), poi.website(),
			new Coordinate(poi.lon(), poi.lat()));
	}

	private static String symbolOf(PoiType type) {
		return switch (type) {
			case SUPERMARKET, CONVENIENCE -> "Shopping Center";
			case BAKERY, CAFE, ICE_CREAM, HUT -> "Restaurant";
			case FUEL -> "Gas Station";
			// they are of interest because of their water
			case CEMETERY, DRINKING_WATER -> "Drinking Water";
			case HOTEL, GUEST_HOUSE, HOSTEL -> "Lodging";
			case CAMP_SITE -> "Campground";
			case OTHER -> "Flag, Blue";
		};
	}

	public static List<RememberedPoi> toPois(List<TrackPlace> places) {
		return IntStream.range(0, places.size()).mapToObj(i -> toPoi("gpx/" + (i + 1), places.get(i))).toList();
	}

	/** Files of Wegelust start with the type, which is more precise than the symbol. Null for other files. */
	private static @Nullable PoiType described(TrackPlace place) {
		String description = place.description() == null ? "" : place.description();
		return Arrays.stream(PoiType.values())
			.filter(type -> description.equals(label(type)) || description.startsWith(label(type) + ", "))
			.findFirst()
			// the name of this type until December 2026
			.orElse(description.equals(OLD_OTHER) || description.startsWith(OLD_OTHER + ", ") ? PoiType.OTHER : null);
	}

	private static RememberedPoi toPoi(String id, TrackPlace place) {
		String description = place.description() == null ? "" : place.description();
		PoiType described = described(place);
		PoiType type = described == null ? typeOf(place.symbol()) : described;
		int comma = described == null ? -1 : description.indexOf(", ");
		String openingHours = comma == -1 ? null : description.substring(comma + 2);
		String name = place.name() == null || place.name().equals(label(type)) || (type == PoiType.OTHER && place.name().equals(OLD_OTHER))
			? null : place.name();
		return new RememberedPoi(id, type, shorten(name), shorten(openingHours), website(place.website()),
			false, false, place.position().lon(), place.position().lat());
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
			case CAFE -> "Café";
			case ICE_CREAM -> "Eisdiele";
			case FUEL -> "Tankstelle";
			case CEMETERY -> "Friedhof";
			case HUT -> "Hütte";
			case DRINKING_WATER -> "Trinkwasser";
			case HOTEL -> "Hotel";
			case GUEST_HOUSE -> "Pension";
			case HOSTEL -> "Hostel";
			case CAMP_SITE -> "Campingplatz";
			case OTHER -> "Sonstiger POI";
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
