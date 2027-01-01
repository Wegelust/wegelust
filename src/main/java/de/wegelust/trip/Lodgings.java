package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiPreference;
import de.wegelust.poi.PoiService.Poi;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Chooses the lodgings that are suitable for a night. */
final class Lodgings {

	/** There has to be another lodging within this distance, in case the first one is booked out. */
	static final double ALTERNATIVE_METERS = 5000;
	/** The same lodging may be mapped twice, as a building and as a point. */
	private static final double SAME_PLACE = 50;
	private static final double SAME_NAME = 300;
	/** Of many lodgings in a town a few are enough. */
	private static final double SECTION = 1000;
	private static final int PER_SECTION = 3;
	private static final double DEGREES = ALTERNATIVE_METERS / 111_000;

	private Lodgings() {
	}

	/**
	 * @param all         also those that are too far away from the way, because they may be an alternative
	 * @param maxDistance to the way in meters
	 * @return those with an alternative, sorted by their distance from the start
	 */
	static List<Poi> suitable(Collection<Poi> all, int maxDistance) {
		Map<Long, List<Poi>> sections = new HashMap<>();
		all.stream()
			.filter(poi -> poi.distanceToRoute() <= maxDistance)
			// only a selection for the planner, which weighs them against their distance
			.sorted(PoiPreference.bikeFriendlyFirst(Poi::distanceToRoute))
			.forEach(poi -> {
				List<Poi> section = sections.computeIfAbsent((long) (poi.distanceFromStart() / SECTION), _ -> new ArrayList<>());
				if (section.size() < PER_SECTION && hasAlternative(poi, all)) {
					section.add(poi);
				}
			});
		return sections.values().stream().flatMap(List::stream)
			.sorted(Comparator.comparingDouble(Poi::distanceFromStart))
			.toList();
	}

	static boolean hasAlternative(Poi lodging, Collection<Poi> all) {
		return all.stream().anyMatch(other -> isAlternative(lodging, other));
	}

	private static boolean isAlternative(Poi lodging, Poi other) {
		// much faster than the exact distance
		if (Math.abs(lodging.lat() - other.lat()) > DEGREES || lodging.id().equals(other.id())) {
			return false;
		}
		double distance = Geo.distance(new Coordinate(lodging.lon(), lodging.lat()), new Coordinate(other.lon(), other.lat()));
		boolean sameName = lodging.name() != null && lodging.name().equalsIgnoreCase(other.name());
		return distance <= ALTERNATIVE_METERS && distance > (sameName ? SAME_NAME : SAME_PLACE);
	}
}
