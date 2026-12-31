package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.Bike;
import de.wegelust.routing.DeadEnds;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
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
 * @param surfaces    of the whole round trip
 * @param cells       where it leads along, to compare it with others
 * @param riddenShare part that has been ridden before, null without any recording
 * @param trailStarts where trails begin, empty unless it is for a mountain bike
 * @param cost        how far it is from what was asked for, 0 is perfect. {@link Newness} is not part of it.
 */
record Candidate(List<Coordinate> waypoints, List<Double> waypointDistances, List<Coordinate> coordinates, double distance, double ascent,
				 List<SurfaceSection> surfaces, Set<Cell> cells, @Nullable Double riddenShare, boolean distanceFits, boolean ascentFits, List<Coordinate> trailStarts,
				 double cost) {

	private static final double DISTANCE_WEIGHT = 4;
	private static final double ASCENT_WEIGHT = 2;
	private static final double REPEATED_WEIGHT = 1.5;
	/** With a road bike 1 km of gravel in 60 km is as bad as 8 % too many or too few kilometers. */
	private static final double UNPAVED_WEIGHT = 20;
	private static final double TRAILS_WEIGHT = 1.5;
	/** Between several trails of a hill the same way up is fine. */
	private static final double REPEATED_WITH_MTB_WEIGHT = 0.5;
	/** More trails than this are hardly possible, because the way up needs other ones. */
	private static final double MANY_TRAILS = 0.4;
	/** Small differences to the wanted value still matter a little within the tolerance. */
	private static final double WITHIN_TOLERANCE_WEIGHT = 0.1;
	/** Keeps the cost of the ascent reasonable for flat tours. */
	private static final double MIN_ASCENT = 200;
	/** Coming back to a place sooner than this is a bend, not a repeated way. */
	private static final double MIN_LOOP_METERS = 300;

	/** @return empty if nothing remains after removing the detours to the waypoints */
	static Optional<Candidate> of(List<Leg> legs, Criteria criteria, RiddenWays riddenWays) {
		List<Leg> trimmed = DeadEnds.remove(legs);
		// without the detour to a waypoint there may be nothing left before it, then it is not needed
		while (trimmed.size() > 1 && trimmed.stream().anyMatch(leg -> leg.coordinates().size() < 2)) {
			trimmed = DeadEnds.remove(trimmed.stream().filter(leg -> leg.coordinates().size() >= 2).toList());
		}
		if (trimmed.size() < 2) {
			return Optional.empty();
		}
		List<Coordinate> waypoints = new ArrayList<>(List.of(criteria.start()));
		trimmed.stream().skip(1).forEach(leg -> waypoints.add(leg.coordinates().getFirst()));
		List<Coordinate> line = trimmed.stream().flatMap(leg -> leg.coordinates().stream()).toList();
		double distance = Geo.length(line);
		double[] distances = Geo.cumulativeDistances(line);
		List<Double> waypointDistances = new ArrayList<>();
		List<SurfaceSection> surfaces = new ArrayList<>();
		int legStart = 0;
		for (Leg leg : trimmed) {
			waypointDistances.add(distances[legStart]);
			surfaces.addAll(leg.surfacesFrom(distances[legStart]));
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

		boolean mountainBike = criteria.profile().bike() == Bike.MTB;
		double cost = DISTANCE_WEIGHT * deviation(criteria.distance(), distance, 1)
			+ (mountainBike ? REPEATED_WITH_MTB_WEIGHT : REPEATED_WEIGHT) * repeated / Math.max(1, steps);
		if (criteria.ascent() != null) {
			cost += ASCENT_WEIGHT * deviation(criteria.ascent(), ascent, MIN_ASCENT);
		}
		if (criteria.profile().bike() == Bike.ROAD) {
			cost += UNPAVED_WEIGHT * unpavedMeters(surfaces) / Math.max(1, distance);
		}
		Trails trails = mountainBike ? Trails.of(legs, criteria.profile()) : Trails.NONE;
		if (mountainBike) {
			cost += TRAILS_WEIGHT * Math.max(0, 1 - trails.share(line) / MANY_TRAILS);
		}
		return Optional.of(new Candidate(waypoints, waypointDistances, line, distance, ascent,
			SurfaceSection.join(surfaces), Set.copyOf(firstVisit.keySet()), riddenShare,
			criteria.distance().fits(distance), criteria.ascent() == null || criteria.ascent().fits(ascent),
			trails.starts(), cost));
	}

	boolean fits() {
		return distanceFits && ascentFits;
	}

	/** Part of the shorter round trip that both have in common, from 0 to 1. */
	double similarity(Candidate other) {
		return Grid.similarity(cells, other.cells);
	}

	/** Where the surface is not known, it probably is paved. */
	private static double unpavedMeters(List<SurfaceSection> surfaces) {
		return surfaces.stream().filter(section -> section.surface() != Surface.UNKNOWN && !section.surface().isPaved())
			.mapToDouble(section -> section.toMeters() - section.fromMeters()).sum();
	}

	private static double deviation(Criteria.Target target, double actual, double minValue) {
		double deviation = Math.abs(actual - target.value());
		return Math.max(0, deviation - target.tolerance()) / Math.max(minValue, target.value())
			+ WITHIN_TOLERANCE_WEIGHT * Math.min(1, deviation / target.tolerance());
	}
}
