package de.wegelust.highlight;

import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A point that a user recommends, as part of a tour, recording or file.
 *
 * @param id       unique among the highlights of a tour or recording
 * @param poiType  what it is besides a highlight, null if that is not known
 * @param archived whether it does not exist any longer
 * @param pictures their ids
 * @param fromOthers whether somebody else has shared it
 * @param creator  who that was, null if the account has been deleted
 */
public record Highlight(String id, String name, @Nullable String description, @Nullable PoiType poiType, double lon, double lat,
						boolean archived, List<Long> pictures, boolean fromOthers, @Nullable String creator) {

	private static final String PREFIX = "highlight/";

	public Highlight(String id, String name, @Nullable PoiType poiType, double lon, double lat) {
		this(id, name, null, poiType, lon, lat, false, List.of(), false, null);
	}

	/** For those that are stored, waypoints refer to them with it. */
	public static String idOf(long highlightId) {
		return PREFIX + highlightId;
	}

	/** Whether a waypoint refers to a highlight, and not to a place of OpenStreetMap. */
	public static boolean isId(String id) {
		return id.matches(PREFIX + "\\d{1,18}");
	}

	static long parseId(String id) {
		return Long.parseLong(id.substring(PREFIX.length()));
	}
}
