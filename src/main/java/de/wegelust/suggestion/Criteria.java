package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.routing.BikeProfile;
import de.wegelust.supply.WantedStop;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What the suggested round trips should be like.
 *
 * @param stops empty if supplies do not matter
 */
public record Criteria(Coordinate start, BikeProfile profile, Target distance, @Nullable Target ascent, Ways ways,
					   List<WantedStop> stops) {

	/** All values are in meters. */
	public record Target(double value, double tolerance) {

		boolean fits(double actual) {
			return Math.abs(actual - value) <= tolerance;
		}
	}

	public enum Ways {
		/** Prefers ways that have been ridden before. */
		KNOWN,
		SOME_NEW,
		MANY_NEW,
		/** Prefers ways that have not been ridden yet. */
		NEW
	}
}
