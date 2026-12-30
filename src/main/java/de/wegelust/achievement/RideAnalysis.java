package de.wegelust.achievement;

import de.wegelust.analysis.Climb;
import de.wegelust.analysis.ElevationProfile;
import de.wegelust.geo.Coordinate;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What the line of a ride tells about it.
 *
 * @param heights      in even steps from the start to the end
 * @param highestAt    distance from the start of the ride
 * @param steepest     empty if the ride is too short, or the elevations can not be true
 * @param largestClimb the one with the most ascent
 */
record RideAnalysis(List<Double> heights, double highest, double highestAt, Optional<Climb> steepest, Optional<Climb> largestClimb) {

	/** Enough for the width of a screen. */
	private static final int MAX_HEIGHTS = 500;
	private static final double METERS_PER_HEIGHT = 200;
	/** In galleries and tunnels the elevation is the one of the mountain above, which looks like a ramp. */
	private static final double MAX_GRADIENT = 0.25;
	private static final double CLIMB_MIN_LENGTH = 200;
	private static final double CLIMB_MIN_GRADIENT = 0.03;

	/** Empty without elevations. */
	static Optional<RideAnalysis> of(List<Coordinate> line, double distanceMeters) {
		ElevationProfile profile = ElevationProfile.of(line);
		return profile.highest().map(highest -> new RideAnalysis(
			profile.heights((int) Math.clamp(distanceMeters / METERS_PER_HEIGHT, 2, MAX_HEIGHTS)),
			highest.elevation(), highest.atMeters(),
			profile.steepest().filter(climb -> climb.gradient() > 0 && climb.gradient() <= MAX_GRADIENT),
			profile.climbs(CLIMB_MIN_LENGTH, CLIMB_MIN_GRADIENT).stream().max(Comparator.comparingDouble(Climb::ascent))));
	}

	/** Difference between the highest and the lowest point. */
	double relief() {
		return highest - heights.stream().mapToDouble(Double::doubleValue).min().orElse(highest);
	}
}
