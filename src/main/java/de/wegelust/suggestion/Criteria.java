package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.routing.BikeProfile;
import de.wegelust.supply.Supply;
import org.jspecify.annotations.Nullable;

/** What the suggested round trips should be like. */
public record Criteria(Coordinate start, BikeProfile profile, Target distance, @Nullable Target ascent, Ways ways,
					   @Nullable Supply supply) {

	/** All values are in meters. */
	public record Target(double value, double tolerance) {

		boolean fits(double actual) {
			return Math.abs(actual - value) <= tolerance;
		}
	}

	public enum Ways {
		ANY,
		/** Prefers ways that have not been ridden yet. */
		NEW,
		/** Prefers ways that have been ridden before. */
		KNOWN
	}
}
