package de.wegelust.analysis;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * When a ride took place and where it was interrupted. It does not matter whether the device kept recording during a
 * stop or paused by itself, which leaves a gap between two points.
 */
public record RideTimes(Instant start, Instant end, List<Stop> stops) {

	/** Positions differ that much although the bike is not moving. */
	private static final double STANDING_RADIUS = 15;
	/** Anything shorter could also be slow riding. */
	private static final long MIN_STOP_SECONDS = 15;
	private static final double WALKING_SPEED = 1;
	/** Moving the bike for a moment does not end a stop. */
	private static final long SAME_STOP_SECONDS = 60;
	private static final double SAME_STOP_METERS = 50;

	/**
	 * @param times one for each coordinate, null where it is not known
	 * @return empty if there are no times to tell a duration
	 */
	public static Optional<RideTimes> of(List<Coordinate> line, List<@Nullable Instant> times) {
		double[] distances = Geo.cumulativeDistances(line);
		List<Point> points = new ArrayList<>();
		for (int i = 0; i < Math.min(line.size(), times.size()); i++) {
			Instant time = times.get(i);
			// clocks are corrected while riding, time never goes back
			if (time != null && (points.isEmpty() || time.isAfter(points.getLast().time))) {
				points.add(new Point(time, line.get(i), distances[i]));
			}
		}
		if (points.size() < 2) {
			return Optional.empty();
		}
		return Optional.of(new RideTimes(points.getFirst().time, points.getLast().time, findStops(points)));
	}

	private static List<Stop> findStops(List<Point> points) {
		List<Stop> stops = new ArrayList<>();
		Point lastEnd = null;
		int i = 0;
		while (i < points.size() - 1) {
			Point first = points.get(i);
			int end = endOfStop(points, i);
			if (end == i) {
				i++;
				continue;
			}
			Point last = points.get(end);
			if (lastEnd != null && seconds(lastEnd, first) <= SAME_STOP_SECONDS
				&& Geo.distance(lastEnd.position, first.position) <= SAME_STOP_METERS) {
				Stop previous = stops.removeLast();
				stops.add(new Stop(previous.start, last.time, previous.atMeters));
			} else {
				stops.add(new Stop(first.time, last.time, first.meters));
			}
			lastEnd = last;
			i = end;
		}
		return List.copyOf(stops);
	}

	/** Index of the last point of the stop that begins at the given one, or the same index if there is none. */
	private static int endOfStop(List<Point> points, int start) {
		Point first = points.get(start);
		int end = start;
		while (end + 1 < points.size()
			&& Geo.distance(first.position, points.get(end + 1).position) <= STANDING_RADIUS) {
			end++;
		}
		if (end > start && seconds(first, points.get(end)) >= MIN_STOP_SECONDS) {
			return end;
		}
		// the device paused by itself and continued a bit further away
		Point next = points.get(start + 1);
		long gap = seconds(first, next);
		return gap >= MIN_STOP_SECONDS && Geo.distance(first.position, next.position) / gap < WALKING_SPEED
			? start + 1 : start;
	}

	private static long seconds(Point from, Point to) {
		return Duration.between(from.time, to.time).toSeconds();
	}

	public Duration elapsed() {
		return Duration.between(start, end);
	}

	public Duration standing() {
		return stops.stream().map(Stop::duration).reduce(Duration.ZERO, Duration::plus);
	}

	public Duration moving() {
		return elapsed().minus(standing());
	}

	/** Stops that last at least as long as given. */
	public List<Stop> pauses(Duration minimum) {
		return stops.stream().filter(stop -> stop.duration().compareTo(minimum) >= 0).toList();
	}

	/** @param atMeters distance from the start of the ride */
	public record Stop(Instant start, Instant end, double atMeters) {

		public Duration duration() {
			return Duration.between(start, end);
		}
	}

	private record Point(Instant time, Coordinate position, double meters) {
	}
}
