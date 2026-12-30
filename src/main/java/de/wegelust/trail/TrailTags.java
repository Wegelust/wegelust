package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Tells from the tags of OpenStreetMap which ways are trails that may be ridden. */
public final class TrailTags {

	private static final Set<String> WAYS = Set.of("path", "track", "footway", "bridleway", "cycleway");
	/** The same as in the profile for BRouter. */
	private static final Set<String> FORBIDDEN = Set.of("no", "private", "agricultural", "forestry", "military");
	private static final Set<String> FORBIDDEN_FOR_BIKES = Set.of("no", "private", "dismount");

	private TrailTags() {
	}

	/** Null if it is no trail or if riding there is forbidden. */
	public static @Nullable TrailWay read(long id, Map<String, String> tags, List<Coordinate> line) {
		String scale = tags.getOrDefault("mtb:scale", "");
		String way = tags.getOrDefault("highway", "");
		if (line.size() < 2 || !scale.matches("[0-6][+-]?") || !WAYS.contains(way) || isForbidden(tags)) {
			return null;
		}
		int level = scale.charAt(0) - '0';
		if (level == 0 && !way.equals("path")) {
			// an ordinary track in the forest
			return null;
		}
		boolean forBikes = "designated".equals(tags.get("bicycle")) || tags.containsKey("mtb:type");
		String oneway = tags.getOrDefault("oneway", "");
		boolean bothWays = "no".equals(tags.get("oneway:bicycle"));
		boolean backwards = oneway.equals("-1");
		return new TrailWay(id, tags.get("name"), level, !bothWays && (backwards || Set.of("yes", "true", "1").contains(oneway)),
			forBikes, backwards ? line.reversed() : line);
	}

	private static boolean isForbidden(Map<String, String> tags) {
		String bicycle = tags.get("bicycle");
		if (bicycle != null) {
			return FORBIDDEN_FOR_BIKES.contains(bicycle);
		}
		return FORBIDDEN.contains(tags.getOrDefault("vehicle", tags.getOrDefault("access", "")));
	}
}
