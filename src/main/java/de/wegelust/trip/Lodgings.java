package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiPreference;
import de.wegelust.poi.PoiService.Poi;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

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
	/** Lodgings this close behind each other along the way are in the same town. */
	private static final double SAME_TOWN = 2000;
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

	/**
	 * The best lodging in the same town as the closest one.
	 *
	 * @param lodgings sorted by their distance from the start
	 * @param closest  index of the closest one
	 * @param meters   what "close" means
	 * @return null if there are no lodgings
	 */
	static @Nullable Poi bestInTown(List<Poi> lodgings, int closest, ToDoubleFunction<Poi> meters) {
		if (lodgings.isEmpty()) {
			return null;
		}
		double town = lodgings.get(closest).distanceFromStart();
		int from = closest;
		while (from > 0 && town - lodgings.get(from - 1).distanceFromStart() < SAME_TOWN) {
			from--;
		}
		int to = closest + 1;
		while (to < lodgings.size() && lodgings.get(to).distanceFromStart() - town < SAME_TOWN) {
			to++;
		}
		return Collections.min(lodgings.subList(from, to),
			Comparator.comparingDouble(poi -> PoiPreference.ratedMeters(poi, meters.applyAsDouble(poi))));
	}

	static boolean hasAlternative(Poi lodging, Collection<Poi> all) {
		return all.stream().anyMatch(other -> isAlternative(lodging, other));
	}

	private static boolean isAlternative(Poi lodging, Poi other) {
		return isAlternative(lodging.id(), lodging.name(), new Coordinate(lodging.lon(), lodging.lat()), other);
	}

	static boolean isAlternative(String id, @Nullable String name, Coordinate position, Poi other) {
		// much faster than the exact distance
		if (Math.abs(position.lat() - other.lat()) > DEGREES || id.equals(other.id())) {
			return false;
		}
		double distance = Geo.distance(position, new Coordinate(other.lon(), other.lat()));
		boolean sameName = name != null && name.equalsIgnoreCase(other.name());
		return distance <= ALTERNATIVE_METERS && distance > (sameName ? SAME_NAME : SAME_PLACE);
	}
}
