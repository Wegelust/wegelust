package de.radtour.suggestion;

import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
import de.radtour.geo.Grid;
import de.radtour.geo.Grid.Cell;
import de.radtour.heatmap.RiddenWays;
import de.radtour.routing.RoutingProvider.Leg;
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
		List<Leg> trimmed = removeDeadEnds(legs);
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
		Set<Cell> smaller = cells.size() < other.cells.size() ? cells : other.cells;
		Set<Cell> larger = smaller == cells ? other.cells : cells;
		return smaller.isEmpty() ? 1 : (double) smaller.stream().filter(larger::contains).count() / smaller.size();
	}

	private static double deviation(Criteria.Target target, double actual, double minValue) {
		double deviation = Math.abs(actual - target.value());
		return Math.max(0, deviation - target.tolerance()) / Math.max(minValue, target.value())
			+ WITHIN_TOLERANCE_WEIGHT * Math.min(1, deviation / target.tolerance());
	}

	/**
	 * The waypoints are arbitrary points, so the route often leaves its way just to reach one and then turns around.
	 * Such a waypoint is moved back to where the route turns off.
	 */
	private static List<Leg> removeDeadEnds(List<Leg> legs) {
		List<Leg> result = new ArrayList<>(legs);
		for (int i = 1; i < result.size(); i++) {
			List<Coordinate> before = result.get(i - 1).coordinates();
			List<Coordinate> after = result.get(i).coordinates();
			int common = 0;
			while (common < Math.min(before.size(), after.size())
				&& isSamePlace(before.get(before.size() - 1 - common), after.get(common))) {
				common++;
			}
			if (common > 1) {
				result.set(i - 1, shorten(result.get(i - 1), 0, before.size() - common + 1));
				result.set(i, shorten(result.get(i), common - 1, after.size()));
			}
		}
		return result;
	}

	private static boolean isSamePlace(Coordinate a, Coordinate b) {
		return a.lon() == b.lon() && a.lat() == b.lat();
	}

	/** The routing service filters elevations differently, so its ascent is reduced proportionally. */
	private static Leg shorten(Leg leg, int from, int to) {
		List<Coordinate> remaining = leg.coordinates().subList(from, to);
		double before = Geo.ascent(leg.coordinates());
		double ascent = before == 0 ? leg.ascentMeters() : leg.ascentMeters() * Geo.ascent(remaining) / before;
		return new Leg(remaining, ascent);
	}
}
