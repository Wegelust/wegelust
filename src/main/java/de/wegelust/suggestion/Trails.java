package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.routing.Trail;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The trails that a calculated round trip uses.
 *
 * @param values how much the way that ends at a position counts as a trail, from 0 to 1. Others are missing.
 * @param starts where the longer trails begin, in the direction they are ridden
 */
record Trails(Map<Coordinate, Double> values, List<Coordinate> starts) {

	/** Riding up a trail is not what it is for. */
	private static final double UPHILL = 0.3;
	/** Uphill is only what climbs at least so much between two points, the elevation is not that exact. */
	private static final double MIN_CLIMB_METERS = 3;

	static final Trails NONE = new Trails(Map.of(), List.of());

	/** It is not worth leading a round trip to shorter ones. */
	private static final double MIN_LENGTH_METERS = 300;

	static Trails of(List<Leg> legs, BikeProfile profile) {
		Map<Coordinate, Double> values = new HashMap<>();
		List<Coordinate> starts = new ArrayList<>();
		for (Leg leg : legs) {
			List<Coordinate> line = leg.coordinates();
			double[] distances = Geo.cumulativeDistances(line);
			int section = 0;
			int trailStart = -1;
			for (int i = 1; i < line.size(); i++) {
				double middle = (distances[i - 1] + distances[i]) / 2;
				while (section < leg.surfaces().size() - 1 && leg.surfaces().get(section).toMeters() < middle) {
					section++;
				}
				Trail trail = leg.surfaces().isEmpty() ? null : leg.surfaces().get(section).trail();
				double value = trail == null ? 0 : value(trail == Trail.UNKNOWN ? 0 : trail.ordinal(), profile);
				if (value > 0) {
					values.put(line.get(i), isUphill(line, distances, i) ? UPHILL * value : value);
				}
				boolean good = trail != null && trail != Trail.UNKNOWN && trail != Trail.S0;
				if (good && trailStart == -1) {
					trailStart = i - 1;
				}
				boolean ends = !good || i == line.size() - 1;
				if (ends && trailStart != -1) {
					if (distances[good ? i : i - 1] - distances[trailStart] >= MIN_LENGTH_METERS) {
						starts.add(line.get(trailStart));
					}
					trailStart = -1;
				}
			}
		}
		return new Trails(values, starts);
	}

	/**
	 * Those who choose difficult trails want to ride them, easier ones are less fun for them. S0 may be an ordinary track in
	 * the forest, and paths without a difficulty may be anything.
	 */
	static double value(int level, BikeProfile profile) {
		if (level == 0) {
			return profile == BikeProfile.MTB_EASY ? 0.3 : 0.15;
		}
		return switch (maxLevel(profile) - level) {
			case 0 -> 1;
			case 1 -> 0.7;
			default -> 0.45;
		};
	}

	static int maxLevel(BikeProfile profile) {
		return switch (profile) {
			case MTB_EASY -> 1;
			case MTB_MEDIUM -> 2;
			default -> 3;
		};
	}

	/** Looks at the last hundred meters, because the points may be close to each other. */
	private static boolean isUphill(List<Coordinate> line, double[] distances, int index) {
		int from = index;
		while (from > 0 && distances[index] - distances[from] < 100) {
			from--;
		}
		Double before = line.get(from).elevation();
		Double after = line.get(index).elevation();
		return before != null && after != null && after - before > MIN_CLIMB_METERS;
	}

	/** Part of the line that uses trails, from 0 to 1. Using one again does not count. The line may be shorter than the legs were. */
	double share(List<Coordinate> line) {
		double total = 0;
		double onTrails = 0;
		Set<Coordinate> used = new HashSet<>();
		for (int i = 1; i < line.size(); i++) {
			double length = Geo.distance(line.get(i - 1), line.get(i));
			total += length;
			if (used.add(line.get(i))) {
				onTrails += length * values.getOrDefault(line.get(i), 0.0);
			}
		}
		return total == 0 ? 0 : onTrails / total;
	}
}
