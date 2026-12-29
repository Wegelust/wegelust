package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.DeadEnds;
import de.wegelust.routing.RoutingProvider.Leg;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A calculated round trip.
 *
 * @param waypoints   including the start as first element
 * @param waypointDistances where they are along the round trip, in meters from the start
 * @param cells       where it leads along, to compare it with others
 * @param riddenShare part that has been ridden before, null without any recording
 * @param cost        how far it is from what was asked for, 0 is perfect
 */
record Candidate(List<Coordinate> waypoints, List<Double> waypointDistances, List<Coordinate> coordinates, double distance, double ascent,
				 Set<Cell> cells, @Nullable Double riddenShare, boolean distanceFits, boolean ascentFits, double cost) {

	private static final double DISTANCE_WEIGHT = 4;
	private static final double ASCENT_WEIGHT = 2;
	private static final double REPEATED_WEIGHT = 1.5;
	private static final double WAYS_WEIGHT = 0.5;
	/** Small differences to the wanted value still matter a little within the tolerance. */
	private static final double WITHIN_TOLERANCE_WEIGHT = 0.1;
	/** Keeps the cost of the ascent reasonable for flat tours. */
	private static final double MIN_ASCENT = 200;
	/** Coming back to a place sooner than this is a bend, not a repeated way. */
	private static final double MIN_LOOP_METERS = 300;

	/** @return empty if nothing remains after removing the detours to the waypoints */
	static Optional<Candidate> of(List<Leg> legs, Criteria criteria, RiddenWays riddenWays) {
		List<Leg> trimmed = DeadEnds.remove(legs);
		if (trimmed.stream().anyMatch(leg -> leg.coordinates().size() < 2)) {
			return Optional.empty();
		}
		List<Coordinate> waypoints = new ArrayList<>(List.of(criteria.start()));
		trimmed.stream().skip(1).forEach(leg -> waypoints.add(leg.coordinates().getFirst()));
		List<Coordinate> line = trimmed.stream().flatMap(leg -> leg.coordinates().stream()).toList();
		double distance = Geo.length(line);
		double[] distances = Geo.cumulativeDistances(line);
		List<Double> waypointDistances = new ArrayList<>();
		int legStart = 0;
		for (Leg leg : trimmed) {
			waypointDistances.add(distances[legStart]);
			legStart += leg.coordinates().size();
		}
		double ascent = trimmed.stream().mapToDouble(Leg::ascentMeters).sum();

		Map<Cell, Integer> firstVisit = new HashMap<>();
		int steps = 0;
		int repeated = 0;
		for (Coordinate point : Grid.resample(line).stream().flatMap(List::stream).toList()) {
			Integer first = firstVisit.putIfAbsent(Cell.of(point), steps);
			if (first != null && (steps - first) * Grid.STEP_METERS > MIN_LOOP_METERS) {
				repeated++;
			}
			steps++;
		}
		Double riddenShare = riddenWays.isEmpty() ? null : riddenWays.share(line);

		double cost = DISTANCE_WEIGHT * deviation(criteria.distance(), distance, 1)
			+ REPEATED_WEIGHT * repeated / Math.max(1, steps);
		if (criteria.ascent() != null) {
			cost += ASCENT_WEIGHT * deviation(criteria.ascent(), ascent, MIN_ASCENT);
		}
		if (riddenShare != null) {
			cost += WAYS_WEIGHT * switch (criteria.ways()) {
				case ANY -> 0;
				case NEW -> riddenShare;
				case KNOWN -> 1 - riddenShare;
			};
		}
		return Optional.of(new Candidate(waypoints, waypointDistances, line, distance, ascent, Set.copyOf(firstVisit.keySet()), riddenShare,
			criteria.distance().fits(distance), criteria.ascent() == null || criteria.ascent().fits(ascent), cost));
	}

	boolean fits() {
		return distanceFits && ascentFits;
	}

	/** Part of the shorter round trip that both have in common, from 0 to 1. */
	double similarity(Candidate other) {
		return Grid.similarity(cells, other.cells);
	}

	private static double deviation(Criteria.Target target, double actual, double minValue) {
		double deviation = Math.abs(actual - target.value());
		return Math.max(0, deviation - target.tolerance()) / Math.max(minValue, target.value())
			+ WITHIN_TOLERANCE_WEIGHT * Math.min(1, deviation / target.tolerance());
	}
}
