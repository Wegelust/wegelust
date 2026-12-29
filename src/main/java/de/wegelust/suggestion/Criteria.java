package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiType;
import de.wegelust.routing.BikeProfile;
import org.jspecify.annotations.Nullable;

import java.util.Set;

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

	/**
	 * @param maxGapMeters longest acceptable distance without supplies, null if it does not matter
	 * @param halfway      whether there should be supplies around the middle of the tour
	 */
	public record Supply(Set<PoiType> types, int maxDistanceMeters, @Nullable Integer maxGapMeters, boolean halfway) {
	}
}
