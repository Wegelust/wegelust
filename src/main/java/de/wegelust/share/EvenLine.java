package de.wegelust.share;

import de.wegelust.analysis.RideTimes;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A recorded line with new points that are all equally far apart. Devices often write one each second, so the recorded ones tell
 * how fast somebody was, and where they stopped.
 *
 * @param recordedMeters for each point how far along the recorded line it is
 * @param meters         for each point how far along the new line it is
 */
record EvenLine(List<Coordinate> coordinates, double[] recordedMeters, double[] meters) {

	/** Larger than what the position of a standing device usually differs. */
	private static final double GAP_METERS = 15;
	private static final int MAX_POINTS = 50_000;
	/** Halves a part of the line so often that the result is accurate to less than a millimeter. */
	private static final int HALVINGS = 30;

	/**
	 * @param line  the whole recorded line
	 * @param times one for each of its points, or none
	 * @param part  the visible part of it, which begins and ends at these distances
	 */
	static EvenLine of(List<Coordinate> line, List<@Nullable Instant> times, List<Coordinate> part, double fromMeters, double toMeters) {
		double[] distances = Geo.cumulativeDistances(line);
		boolean[] standing = standing(line, times);
		double gap = Math.max(GAP_METERS, (toMeters - fromMeters) / MAX_POINTS);
		Builder result = new Builder(gap, part.getFirst());
		for (int i = 0; i < distances.length; i++) {
			if (distances[i] > fromMeters && distances[i] < toMeters && !standing[i]) {
				result.goTo(line.get(i), distances[i] - fromMeters);
			}
		}
		result.goTo(part.getLast(), toMeters - fromMeters);
		result.add(part.getLast(), toMeters - fromMeters);
		return new EvenLine(List.copyOf(result.points), result.recorded.stream().mapToDouble(Double::doubleValue).toArray(),
			Geo.cumulativeDistances(result.points));
	}

	/** Where the way from a to b gets further away from the center than the radius, from 0 (a) to 1 (b). */
	static double leaving(Coordinate center, double radius, Coordinate a, Coordinate b, double from) {
		double inside = from;
		double outside = 1;
		for (int i = 0; i < HALVINGS; i++) {
			double middle = (inside + outside) / 2;
			if (Geo.distance(center, Geo.between(a, b, middle)) > radius) {
				outside = middle;
			} else {
				inside = middle;
			}
		}
		return outside;
	}

	/** Which points are between the beginning and the end of a stop, where the position only drifts. */
	private static boolean[] standing(List<Coordinate> line, List<@Nullable Instant> times) {
		List<RideTimes.Stop> stops = RideTimes.of(line, times).map(RideTimes::stops).orElse(List.of());
		boolean[] standing = new boolean[line.size()];
		int stop = 0;
		for (int i = 0; i < Math.min(standing.length, times.size()); i++) {
			Instant time = times.get(i);
			while (time != null && stop < stops.size() && !time.isBefore(stops.get(stop).end())) {
				stop++;
			}
			standing[i] = time != null && stop < stops.size() && time.isAfter(stops.get(stop).start());
		}
		return standing;
	}

	/** @return how far along the new line it is */
	double at(double recorded) {
		int index = Arrays.binarySearch(recordedMeters, recorded);
		if (index >= 0) {
			return meters[index];
		}
		int next = -index - 1;
		if (next == 0) {
			return 0;
		}
		if (next == meters.length) {
			return meters[next - 1];
		}
		double share = (recorded - recordedMeters[next - 1]) / (recordedMeters[next] - recordedMeters[next - 1]);
		return meters[next - 1] + share * (meters[next] - meters[next - 1]);
	}

	/** Follows the recorded line, and adds a point each time it is far enough away from the last one. */
	private static final class Builder {

		private final double gap;
		private final List<Coordinate> points = new ArrayList<>();
		private final List<Double> recorded = new ArrayList<>();
		private Coordinate position;
		private double meters = 0;

		private Builder(double gap, Coordinate start) {
			this.gap = gap;
			this.position = start;
			add(start, 0);
		}

		private void add(Coordinate point, double at) {
			points.add(point);
			recorded.add(at);
		}

		private void goTo(Coordinate next, double at) {
			double share = 0;
			while (Geo.distance(points.getLast(), next) > gap) {
				share = leaving(points.getLast(), gap, position, next, share);
				add(Geo.between(position, next, share), meters + share * (at - meters));
			}
			position = next;
			meters = at;
		}
	}
}
