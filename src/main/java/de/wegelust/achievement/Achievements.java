package de.wegelust.achievement;

import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * What a user has achieved on their rides.
 *
 * @param waysMeters length of the different ways, no matter how often they were ridden
 * @param mountains  from the back to the front. Empty if there are no rides with elevations.
 */
public record Achievements(RiderTitle title, int rides, double distanceMeters, double ascentMeters, double waysMeters,
						   List<Mountain> mountains) {

	/**
	 * A ride whose elevations look like a mountain range.
	 *
	 * @param heights in even steps from the start to the end
	 * @param times   how often this way was ridden
	 * @param best    the most impressive one is the first, empty if the ride only completes the picture
	 */
	public record Mountain(long id, String name, @Nullable OffsetDateTime startedAt, double distanceMeters, List<Double> heights,
						   int times, List<Best> best) {

		Mountain withName(String name) {
			return new Mountain(id, name, startedAt, distanceMeters, heights, times, best);
		}
	}

	/** @param atMeters distance from the start of the ride */
	public record Best(Kind kind, double value, double atMeters) {
	}

	/** In the order of how impressive they are. */
	public enum Kind {
		/** Elevation in meters. */
		HIGHEST,
		/** Meters. */
		LONGEST,
		/** Meters of ascent. */
		MOST_ASCENT,
		/** Meters of ascent without going down in between. */
		LARGEST_CLIMB,
		/** Gradient, 0.1 is 10 %. */
		STEEPEST,
		/** Meters without any ascent that take as much strength. */
		HARDEST
	}
}
