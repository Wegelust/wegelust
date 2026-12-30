package de.wegelust.supply;

import de.wegelust.poi.PoiService.Poi;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Chooses the supplies a route should lead to. */
public class SupplyStops {

	/** Supplies between these parts of the distance count as halfway. */
	private static final double HALFWAY_FROM = 0.4;
	private static final double HALFWAY_TO = 0.6;
	/** The ways to the supplies make the round trip a little longer. */
	private static final double GAP_RESERVE = 0.95;
	/** The next supplies are looked for in the last part of the longest acceptable distance. */
	private static final double LATE_PART = 0.4;
	/** Keeps the number of waypoints reasonable. */
	private static final int MAX_STOPS = 50;

	private SupplyStops() {
	}

	/** Whether the position counts as the middle of the distance. */
	public static boolean isHalfway(double position, double distance) {
		return position >= HALFWAY_FROM * distance && position <= HALFWAY_TO * distance;
	}

	/**
	 * As few as possible. If there are not enough supplies, some gaps remain too long.
	 *
	 * @param pois     sorted by their distance from the start
	 * @param distance length of the round trip
	 * @return sorted by their distance from the start
	 */
	public static List<Poi> choose(List<Poi> pois, double distance, Supply supply) {
		List<Poi> stops = new ArrayList<>();
		if (supply.halfway()) {
			pois.stream()
				.filter(poi -> isHalfway(poi.distanceFromStart(), distance))
				// a detour of the maximum distance is as bad as being at the edge of what counts as halfway
				.min(Comparator.comparingDouble(poi ->
					Math.abs(poi.distanceFromStart() / distance - 0.5) / (HALFWAY_TO - 0.5)
						+ poi.distanceToRoute() / supply.maxDistanceMeters()))
				.ifPresent(stops::add);
		}
		if (supply.maxGapMeters() == null) {
			return stops;
		}
		double maxGap = supply.maxGapMeters() * GAP_RESERVE;
		if (stops.isEmpty()) {
			return fill(pois, 0, distance, maxGap);
		}
		Poi middle = stops.getFirst();
		return Stream.of(fill(pois, 0, middle.distanceFromStart(), maxGap), stops,
				fill(pois, middle.distanceFromStart(), distance, maxGap))
			.flatMap(List::stream).toList();
	}

	/** The stops that are necessary between two positions. */
	private static List<Poi> fill(List<Poi> pois, double from, double to, double maxGap) {
		List<Poi> stops = new ArrayList<>();
		double previous = from;
		while (to - previous > maxGap && stops.size() < MAX_STOPS / 2) {
			double last = previous;
			List<Poi> ahead = pois.stream()
				.filter(poi -> poi.distanceFromStart() > last && poi.distanceFromStart() < to)
				.toList();
			if (ahead.isEmpty()) {
				break;
			}
			List<Poi> reachable = ahead.stream().filter(poi -> poi.distanceFromStart() - last <= maxGap).toList();
			Poi next = reachable.stream()
				.filter(poi -> poi.distanceFromStart() - last >= (1 - LATE_PART) * maxGap)
				.min(Comparator.comparingDouble(Poi::distanceToRoute))
				.orElseGet(() -> reachable.isEmpty() ? ahead.getFirst() : reachable.getLast());
			stops.add(next);
			previous = next.distanceFromStart();
		}
		return stops;
	}
}
