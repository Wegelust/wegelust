package de.wegelust.recording;

import de.wegelust.geo.Coordinate;
import de.wegelust.routing.Bike;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * @param times  one for each coordinate, null where it is not known
 * @param moving without stops, null if there are no times
 * @param gpx    the uploaded file without data about the body, null if it contains other tracks as well or is a FIT file
 * @param fit    the uploaded file without data about the body, null if it is a GPX file
 * @param hash   the same for the same ride
 */
public record NewRecording(String name, Bike bike, @Nullable Instant startedAt, List<Coordinate> coordinates,
						   List<@Nullable Instant> times, double distanceMeters, double ascentMeters,
						   @Nullable Duration moving, byte @Nullable [] gpx, byte @Nullable [] fit, String hash) {

	/** Null if there are no times. */
	public @Nullable Instant endedAt() {
		return times.stream().filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
	}
}
