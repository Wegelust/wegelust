package de.radtour.trip;

import de.radtour.geo.Coordinate;
import de.radtour.poi.PoiType;
import de.radtour.routing.BikeProfile;
import de.radtour.routing.DayLimits;
import de.radtour.suggestion.Criteria;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * What a trip of several days should be like.
 *
 * @param days     including the days of rest
 * @param restDays days without riding
 * @param limits   for each day
 */
public record TripCriteria(Coordinate start, Coordinate destination, BikeProfile profile, int days, int restDays,
						   DayLimits limits, Lodging lodging, Criteria.@Nullable Supply supply) {

	/** Somewhat more than wanted is still acceptable. */
	static final double TOLERANCE = 1.1;

	public TripCriteria {
		if (restDays < 0 || days - restDays < 2) {
			throw new IllegalArgumentException("A trip has at least two days of riding");
		}
	}

	int ridingDays() {
		return days - restDays;
	}

	double longestAcceptableTrip() {
		return ridingDays() * limits.distanceMeters() * TOLERANCE;
	}

	/** @param maxDistanceMeters how far they may be away from the way */
	public record Lodging(Set<PoiType> types, int maxDistanceMeters) {
	}
}
