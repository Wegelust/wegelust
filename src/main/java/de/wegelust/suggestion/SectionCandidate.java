package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DeadEnds;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Another way for a {@link Section}.
 *
 * @param between     waypoints between its ends
 * @param riddenShare part that has been ridden before, null without any recording
 * @param cells       where it leads along, to compare it with others
 * @param cost        how much worse or different it is than the previous way, without {@link Newness}
 */
record SectionCandidate(List<Waypoint> between, List<Coordinate> coordinates, double distance, double ascent,
						List<SurfaceSection> surfaces, @Nullable Double riddenShare, Set<Cell> cells, double cost) {

	/** A way that is half as long again is as bad as one with 75 % less of the wanted new ways. */
	private static final double LONGER_WEIGHT = 1.5;
	/** The way may have been chosen because it is long. */
	private static final double SHORTER_WEIGHT = 0.5;
	/** Flatter is not better, because the hills may have been the reason for the route. */
	private static final double ASCENT_WEIGHT = 0.6;
	/** Keeps the cost of the ascent reasonable where it is flat. */
	private static final double MIN_ASCENT = 200;
	/** Also of ways that the rest of the route uses. */
	private static final double REPEATED_WEIGHT = 3;
	/** The same as for round trips. */
	private static final double UNPAVED_WEIGHT = 20;
	/** With a road bike a way with much more gravel than the previous one is no alternative, however new it is. */
	private static final double MAX_MORE_UNPAVED = 0.05;
	private static final double MAX_MORE_UNPAVED_METERS = 300;
	/** Compared to the length of a short part, which may need a longer way around. */
	private static final double MAX_CHANGE = 0.6;
	private static final double MIN_CHANGE_METERS = 1500;
	/** A long part or a whole route should stay about as long as it was planned. */
	private static final double MAX_CHANGE_METERS = 12_000;
	private static final double MAX_CHANGE_OF_LONG = 0.15;

	/**
	 * @param legs from each place of the section to the next one, each of them through points that do not matter by themselves
	 * @return empty if its length is too different, or has too much gravel for a road bike
	 */
	static Optional<SectionCandidate> of(List<List<Leg>> legs, Section section, BikeProfile profile, RiddenWays riddenWays) {
		List<Waypoint> between = new ArrayList<>();
		List<Leg> all = new ArrayList<>();
		for (int i = 0; i < legs.size(); i++) {
			if (i > 0) {
				between.add(section.places().get(i - 1));
			}
			// the way to a place may well be a detour
			List<Leg> trimmed = DeadEnds.removeWithEmptyLegs(legs.get(i));
			trimmed.stream().skip(1).forEach(leg -> between.add(Waypoint.of(leg.coordinates().getFirst())));
			all.addAll(trimmed);
		}
		List<Coordinate> line = all.stream().flatMap(leg -> leg.coordinates().stream()).toList();
		double distance = Geo.length(line);
		double before = Geo.length(section.line());
		if (line.size() < 2 || Math.abs(distance - before) > maxChange(before)) {
			return Optional.empty();
		}
		List<SurfaceSection> surfaces = new ArrayList<>();
		double[] distances = Geo.cumulativeDistances(line);
		int legStart = 0;
		for (Leg leg : all) {
			surfaces.addAll(leg.surfacesFrom(distances[legStart]));
			legStart += leg.coordinates().size();
		}
		double ascent = Geo.ascent(line);
		double ascentBefore = Geo.ascent(section.line());
		double repeated = Grid.repeatedMeters(section.lineWith(line)) - Grid.repeatedMeters(section.lineWith(section.line()));
		double cost = (distance > before ? LONGER_WEIGHT : SHORTER_WEIGHT) * Math.abs(distance - before) / before
			+ ASCENT_WEIGHT * Math.abs(ascent - ascentBefore) / Math.max(MIN_ASCENT, ascentBefore)
			+ REPEATED_WEIGHT * Math.max(0, repeated) / before;
		if (profile.bike() == Bike.ROAD) {
			double unpaved = SurfaceSection.unpavedMeters(surfaces);
			if (unpaved - SurfaceSection.unpavedMeters(section.surfaces()) > Math.max(MAX_MORE_UNPAVED_METERS, MAX_MORE_UNPAVED * before)) {
				return Optional.empty();
			}
			cost += UNPAVED_WEIGHT * unpaved / distance;
		}
		return Optional.of(new SectionCandidate(between, line, distance, ascent, SurfaceSection.join(surfaces),
			riddenWays.isEmpty() ? null : riddenWays.share(line), Grid.cells(line), cost));
	}

	private static double maxChange(double length) {
		double ofShort = Math.clamp(length * MAX_CHANGE, MIN_CHANGE_METERS, MAX_CHANGE_METERS);
		return Math.max(ofShort, length * MAX_CHANGE_OF_LONG);
	}
}
