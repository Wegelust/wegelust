package de.wegelust.recording;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Compares recordings whose times overlap, for example of a watch and a bike computer. */
public final class SameRide {

	/** Devices do not agree about the position, and some leave out points on straight roads. */
	private static final double MAX_METERS = 1000;
	/** Devices measure slightly different lengths. More than that means that one of them missed a part. */
	private static final double MUCH_LONGER = 1.1;

	private SameRide() {
	}

	/**
	 * Nobody rides at two places at the same time. The places are compared because the clock of a device can be wrong.
	 *
	 * @param from the time that both have in common, likewise until
	 */
	public static boolean isSame(List<Coordinate> line, List<@Nullable Instant> times,
								 List<Coordinate> otherLine, List<@Nullable Instant> otherTimes, Instant from, Instant until) {
		int near = 0;
		for (int quarter = 1; quarter <= 3; quarter++) {
			Instant time = from.plus(Duration.between(from, until).multipliedBy(quarter).dividedBy(4));
			if (Geo.distance(positionAt(line, times, time), positionAt(otherLine, otherTimes, time)) <= MAX_METERS) {
				near++;
			}
		}
		return near >= 2;
	}

	private static Coordinate positionAt(List<Coordinate> line, List<@Nullable Instant> times, Instant time) {
		Coordinate nearest = line.getFirst();
		Duration smallest = null;
		for (int i = 0; i < Math.min(line.size(), times.size()); i++) {
			Instant other = times.get(i);
			if (other != null) {
				Duration difference = Duration.between(time, other).abs();
				if (smallest == null || difference.compareTo(smallest) < 0) {
					smallest = difference;
					nearest = line.get(i);
				}
			}
		}
		return nearest;
	}

	/**
	 * The one that missed nothing is better, otherwise the original of a device.
	 *
	 * @param fit whether it is an original, others may have lost something on their way
	 */
	public static boolean isBetter(double meters, boolean fit, double otherMeters, boolean otherFit) {
		if (meters > otherMeters * MUCH_LONGER) {
			return true;
		}
		return fit && !otherFit && otherMeters <= meters * MUCH_LONGER;
	}
}
