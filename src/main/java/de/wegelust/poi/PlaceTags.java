package de.wegelust.poi;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Tells from the tags of OpenStreetMap what a place is. */
public record PlaceTags(Map<String, String> tags) {

	/** Many huts where food is served are only tagged as restaurants, their names tell what they are. */
	private static final Pattern HUT_NAME = Pattern.compile("(^|[^p])alm([ -]|$)|(alp|hütte)([ -]|$)|jausenstation|berghaus|berggast"
		+ "|bergrestaurant|alpengast|alpwirtschaft|alprestaurant",
		Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	private static final Set<String> GASTRONOMY = Set.of("restaurant", "cafe", "biergarten", "pub", "fast_food");

	/** What the place is within the category, or null if it does not belong to it. */
	public @Nullable PoiType type(PoiType.Category category) {
		return switch (category) {
			case SUPPLY -> supplyType();
			case LODGING -> lodgingType();
			case OTHER -> null;
		};
	}

	public @Nullable String name() {
		return tags.get("name");
	}

	public @Nullable String openingHours() {
		return tags.get("opening_hours");
	}

	/** Anyone can edit the tags, so only addresses of websites are accepted. The scheme is often missing. */
	public @Nullable String website() {
		String website = first("website", "contact:website", "url");
		if (website == null) {
			return null;
		}
		String address = website.matches("(?i)[a-z0-9-]+(\\.[a-z0-9-]+)+([/?#].*)?") ? "https://" + website : website;
		return address.matches("(?i)https?://\\S+") ? address : null;
	}

	/** Whether the place is certified to suit cyclists, in Germany by the ADFC. Hardly any other tags tell about that. */
	public boolean bikeFriendly() {
		return tag("bettundbike").equals("yes") || tag("bike_friend").equals("yes");
	}

	/** Whether it is a campsite that is known to have space for tents. Others may have some as well, even if the tags deny it. */
	public boolean tents() {
		return tag("tourism").equals("camp_site") && tag("tents").equals("yes");
	}

	/** The first value of the first of these tags that is present. Several values are separated by semicolons. */
	private @Nullable String first(String... keys) {
		return Arrays.stream(keys)
			.map(key -> tag(key).split(";", 2)[0].strip())
			.filter(value -> !value.isEmpty())
			.findFirst()
			.orElse(null);
	}

	private String tag(String key) {
		return tags.getOrDefault(key, "");
	}

	private @Nullable PoiType supplyType() {
		return switch (tag("shop")) {
			case "supermarket" -> PoiType.SUPERMARKET;
			case "convenience" -> PoiType.CONVENIENCE;
			case "bakery" -> PoiType.BAKERY;
			case "ice_cream" -> PoiType.ICE_CREAM;
			default -> {
				if (tag("amenity").equals("fuel")) {
					yield PoiType.FUEL;
				}
				if (isHut()) {
					yield PoiType.HUT;
				}
				if (isIceCreamParlour()) {
					yield PoiType.ICE_CREAM;
				}
				if (tag("amenity").equals("cafe")) {
					yield PoiType.CAFE;
				}
				if (isDrinkingWater()) {
					yield PoiType.DRINKING_WATER;
				}
				yield tag("amenity").equals("grave_yard") || tag("landuse").equals("cemetery") ? PoiType.CEMETERY : null;
			}
		};
	}

	/** Huts without a host are tagged as "wilderness_hut", there is nothing to eat. */
	private boolean isHut() {
		if (Set.of("no", "private").contains(tag("access"))) {
			return false;
		}
		return tag("tourism").equals("alpine_hut")
			|| (GASTRONOMY.contains(tag("amenity")) && HUT_NAME.matcher(tag("name")).find());
	}

	/** Many of them are only tagged as cafés that serve ice cream. */
	private boolean isIceCreamParlour() {
		return tag("amenity").equals("ice_cream")
			|| (tag("amenity").equals("cafe") && Arrays.asList(tag("cuisine").split("\\s*;\\s*")).contains("ice_cream"));
	}

	/** Fountains only count if their water is known to be drinkable. Campsites and the like also have water, but not for everyone. */
	private boolean isDrinkingWater() {
		String drinkable = tag("drinking_water");
		if (drinkable.equals("no") || Set.of("no", "private", "customers").contains(tag("access"))) {
			return false;
		}
		String amenity = tag("amenity");
		return amenity.equals("drinking_water") || (drinkable.equals("yes")
			&& (Set.of("fountain", "water_point", "watering_place").contains(amenity)
			|| tag("natural").equals("spring")
			|| Set.of("water_tap", "water_well").contains(tag("man_made"))));
	}

	private @Nullable PoiType lodgingType() {
		return switch (tag("tourism")) {
			case "hotel", "motel" -> PoiType.HOTEL;
			case "guest_house" -> PoiType.GUEST_HOUSE;
			case "hostel" -> PoiType.HOSTEL;
			case "camp_site" -> PoiType.CAMP_SITE;
			default -> null;
		};
	}
}
