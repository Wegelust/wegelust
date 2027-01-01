package de.wegelust.trip;

import de.wegelust.poi.PoiPreference;
import de.wegelust.poi.PoiService.Poi;
import de.wegelust.routing.DayLimits;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Divides a way into days. */
class DayPlanner {

	/** The way to a lodging and back is longer than the straight line. */
	private static final double DETOUR = 1.3;
	private static final double ABOVE_DISTANCE_WEIGHT = 4;
	private static final double ABOVE_ASCENT_WEIGHT = 2;
	/** For a day with more ascent than acceptable, which is only chosen if there is nothing better. */
	private static final double TOO_HILLY_COST = 5;
	private static final double TOO_HILLY_WEIGHT = 20;
	/** For each meter to a lodging. */
	private static final double DETOUR_WEIGHT = 0.05 / 1000;
	/** Where a day may end is at most this part of an average day away from an even division. */
	private static final double MAX_SHIFT = 0.45;
	/** Around a day that has to end at a certain place, in meters. */
	private static final double MIN_WINDOW = 10_000;

	private final Way way;
	private final int days;
	private final DayLimits limits;

	/** @param days without those of rest */
	DayPlanner(Way way, int days, DayLimits limits) {
		this.way = way;
		this.days = days;
		this.limits = limits;
	}

	/**
	 * Where each day but the last one may end: late enough that the remaining days suffice, early enough that it is not
	 * too long itself, and not too far from days that are equally exhausting.
	 */
	List<Window> windows() {
		List<Window> windows = new ArrayList<>();
		double average = way.distance() / days;
		double earliest = way.distance();
		double[] earliests = new double[days];
		for (int day = days - 1; day > 0; day--) {
			earliest = startOfDay(earliest);
			earliests[day] = earliest;
		}
		double latest = 0;
		for (int day = 1; day < days; day++) {
			latest = endOfDay(latest);
			double even = evenEnd(day);
			double from = Math.max(earliests[day], even - MAX_SHIFT * average);
			double to = Math.min(latest, even + MAX_SHIFT * average);
			if (to < from) {
				// too long or too hilly for this number of days, so it is best to have equal ones
				from = even - MAX_SHIFT * average / 2;
				to = even + MAX_SHIFT * average / 2;
			}
			double missing = Math.max(0, MIN_WINDOW - (to - from)) / 2;
			windows.add(new Window(Math.max(0, from - missing), Math.min(way.distance(), to + missing)));
		}
		return windows;
	}

	/** Exhausting parts count more than others. */
	private double effort(double meters) {
		return meters / limits.distanceMeters() + way.ascentAt(meters) / limits.ascentMeters();
	}

	private double evenEnd(int day) {
		double wanted = effort(way.distance()) * day / days;
		double[] distances = way.distances();
		int index = 0;
		while (index < distances.length - 1 && effort(distances[index]) < wanted) {
			index++;
		}
		return distances[index];
	}

	private double endOfDay(double start) {
		double end = start;
		for (double meters : way.distances()) {
			if (meters > start && share(start, meters) <= TripCriteria.TOLERANCE) {
				end = meters;
			}
		}
		return end;
	}

	private double startOfDay(double end) {
		for (double meters : way.distances()) {
			if (meters >= end || share(meters, end) <= TripCriteria.TOLERANCE) {
				return Math.min(meters, end);
			}
		}
		return end;
	}

	/** How much of the limits a day uses, 1 is all of the one that is reached first. */
	private double share(double from, double to) {
		return Math.max((to - from) / limits.distanceMeters(),
			(way.ascentAt(to) - way.ascentAt(from)) / limits.ascentMeters());
	}

	/**
	 * Chooses one of the lodgings for each night.
	 *
	 * @param lodgings         sorted by their distance from the start
	 * @param maxDistanceShare longest acceptable day compared to the limit
	 * @param evenness         how important it is that the days are similar
	 * @return empty if a day would become too long
	 */
	Optional<Plan> plan(List<Poi> lodgings, double maxDistanceShare, double evenness) {
		int count = lodgings.size();
		double[][] costs = new double[days][count];
		int[][] previous = new int[days][count];
		for (double[] row : costs) {
			Arrays.fill(row, Double.POSITIVE_INFINITY);
		}
		for (int i = 0; i < count; i++) {
			costs[1][i] = dayCost(null, lodgings.get(i), maxDistanceShare, evenness) + nightCost(lodgings.get(i));
		}
		for (int day = 2; day < days; day++) {
			for (int i = 0; i < count; i++) {
				for (int before = 0; before < i; before++) {
					if (costs[day - 1][before] == Double.POSITIVE_INFINITY) {
						continue;
					}
					double cost = costs[day - 1][before] + nightCost(lodgings.get(i))
						+ dayCost(lodgings.get(before), lodgings.get(i), maxDistanceShare, evenness);
					if (cost < costs[day][i]) {
						costs[day][i] = cost;
						previous[day][i] = before;
					}
				}
			}
		}
		int last = -1;
		double lowest = Double.POSITIVE_INFINITY;
		for (int i = 0; i < count; i++) {
			double cost = costs[days - 1][i] + dayCost(lodgings.get(i), null, maxDistanceShare, evenness);
			if (cost < lowest) {
				lowest = cost;
				last = i;
			}
		}
		if (last == -1) {
			return Optional.empty();
		}
		List<Poi> nights = new ArrayList<>();
		for (int day = days - 1; day > 0; day--) {
			nights.add(lodgings.get(last));
			last = previous[day][last];
		}
		Collections.reverse(nights);
		return Optional.of(rate(nights));
	}

	private static double nightCost(Poi lodging) {
		return DETOUR_WEIGHT * PoiPreference.ratedMeters(lodging, lodging.distanceToRoute());
	}

	/** Between two lodgings, null is the start or the destination. */
	private double dayCost(@Nullable Poi from, @Nullable Poi to, double maxDistanceShare, double evenness) {
		double distance = distanceShare(from, to);
		if (distance > maxDistanceShare) {
			return Double.POSITIVE_INFINITY;
		}
		double ascent = ascentShare(from, to);
		double cost = ABOVE_DISTANCE_WEIGHT * Math.max(0, distance - 1) + ABOVE_ASCENT_WEIGHT * Math.max(0, ascent - 1)
			+ evenness * unevenness(distance, ascent);
		// squared, so that several days are a little too hilly instead of a single one far too much
		return ascent <= TripCriteria.TOLERANCE ? cost
			: cost + TOO_HILLY_COST + TOO_HILLY_WEIGHT * Math.pow(ascent - TripCriteria.TOLERANCE, 2);
	}

	private double distanceShare(@Nullable Poi from, @Nullable Poi to) {
		double meters = (to == null ? way.distance() : to.distanceFromStart()) - (from == null ? 0 : from.distanceFromStart());
		return (meters + detour(from) + detour(to)) / limits.distanceMeters();
	}

	private double ascentShare(@Nullable Poi from, @Nullable Poi to) {
		return ((to == null ? way.ascent() : way.ascentAt(to.distanceFromStart()))
			- (from == null ? 0 : way.ascentAt(from.distanceFromStart()))) / limits.ascentMeters();
	}

	private static double detour(@Nullable Poi lodging) {
		return lodging == null ? 0 : DETOUR * lodging.distanceToRoute();
	}

	/** Compared to an average day. */
	private double unevenness(double distanceShare, double ascentShare) {
		double averageDistance = way.distance() / days / limits.distanceMeters();
		double averageAscent = way.ascent() / days / limits.ascentMeters();
		return Math.pow(distanceShare - averageDistance, 2) + Math.pow(ascentShare - averageAscent, 2);
	}

	private Plan rate(List<Poi> nights) {
		double distance = way.distance();
		double unevenness = 0;
		double highestAscent = 0;
		double usage = 0;
		for (int i = 0; i <= nights.size(); i++) {
			Poi from = i == 0 ? null : nights.get(i - 1);
			Poi to = i == nights.size() ? null : nights.get(i);
			distance += 2 * detour(to);
			unevenness += unevenness(distanceShare(from, to), ascentShare(from, to)) / days;
			highestAscent = Math.max(highestAscent, ascentShare(from, to));
			usage += (Math.min(1, distanceShare(from, to)) + Math.min(1, ascentShare(from, to))) / 2 / days;
		}
		return new Plan(way, nights, distance, way.ascent(), Math.sqrt(unevenness),
			highestAscent <= TripCriteria.TOLERANCE, usage);
	}

	/**
	 * How many nights to stay at each lodging, with the days of rest spread evenly.
	 *
	 * @param nights number of lodgings
	 */
	static int[] nights(int nights, int restDays) {
		int[] result = new int[nights];
		Arrays.fill(result, 1);
		for (int rest = 1; rest <= restDays; rest++) {
			long index = Math.round((double) rest * (nights + 1) / (restDays + 1));
			result[(int) Math.clamp(index, 1, nights) - 1]++;
		}
		return result;
	}

	/** A part of the way, in meters from the start. */
	record Window(double from, double to) {
	}

	/**
	 * A way with a lodging for each night. The values are estimated, because the route does not lead to the lodgings yet.
	 *
	 * @param unevenness 0 if all days are the same
	 * @param ascentFits whether no day has more ascent than acceptable
	 * @param usage      how close the days are to their limits, 1 if all of them reach both
	 */
	record Plan(Way way, List<Poi> nights, double distance, double ascent, double unevenness, boolean ascentFits, double usage) {
	}
}
