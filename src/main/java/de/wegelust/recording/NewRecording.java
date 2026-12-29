package de.wegelust.recording;

import de.wegelust.geo.Coordinate;
import de.wegelust.routing.Bike;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * @param times  one for each coordinate, null where it is not known
 * @param moving without stops, null if there are no times
 * @param gpx    the uploaded file, null if it contains other tracks as well
 * @param hash   the same for the same ride
 */
public record NewRecording(String name, Bike bike, @Nullable Instant startedAt, List<Coordinate> coordinates,
						   List<@Nullable Instant> times, double distanceMeters, double ascentMeters,
						   @Nullable Duration moving, byte @Nullable [] gpx, String hash) {
}
