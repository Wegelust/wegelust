package de.wegelust.supply;

import de.wegelust.poi.PoiPreference;
import de.wegelust.poi.PoiService.Poi;
import de.wegelust.poi.PoiType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Chooses the supplies a route should lead to. */
public class SupplyStops {

	/** The ways to the supplies make the way a little longer. */
	private static final double GAP_RESERVE = 0.95;
	/** The next supplies are looked for in the last part of the longest acceptable distance. */
	private static final double LATE_PART = 0.4;
	/** Keeps the number of waypoints reasonable. */
	private static final int MAX_STOPS = 25;

	/** There is nothing to eat. */
	private static final Set<PoiType> ONLY_WATER = Set.of(PoiType.CEMETERY, PoiType.DRINKING_WATER);

	private SupplyStops() {
	}

	static boolean hasOnlyWater(Poi poi) {
		return ONLY_WATER.contains(poi.type());
	}

	/**
	 * As few as possible. If there are not enough supplies, some gaps remain too long.
	 *
	 * @param pois     sorted by their distance from the start
	 * @param distance length of the way
	 * @return sorted by their distance from the start
	 */
	public static List<Poi> choose(List<Poi> pois, double distance, Supply supply) {
		double maxGap = supply.maxGapMeters() * GAP_RESERVE;
		List<Poi> stops = new ArrayList<>();
		double previous = 0;
		while (distance - previous > maxGap && stops.size() < MAX_STOPS) {
			double last = previous;
			List<Poi> ahead = pois.stream()
				.filter(poi -> poi.distanceFromStart() > last && poi.distanceFromStart() < distance)
				.toList();
			if (ahead.isEmpty()) {
				break;
			}
			List<Poi> reachable = ahead.stream().filter(poi -> poi.distanceFromStart() - last <= maxGap).toList();
			Poi next = reachable.stream()
				.filter(poi -> poi.distanceFromStart() - last >= (1 - LATE_PART) * maxGap)
				.min(Comparator.comparingDouble(poi -> PoiPreference.ratedMeters(poi, poi.distanceToRoute())))
				.orElseGet(() -> reachable.isEmpty() ? ahead.getFirst() : reachable.getLast());
			stops.add(next);
			previous = next.distanceFromStart();
		}
		return stops;
	}
}
