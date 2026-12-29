package de.wegelust.recording;

import de.wegelust.geo.Coordinate;
import de.wegelust.routing.Bike;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/**
 * A ride that actually took place.
 *
 * @param times one for each coordinate, null where it is not known. Empty if the file had no times at all.
 */
public record Recording(long id, String name, Bike bike, @Nullable Instant startedAt,
						List<Coordinate> coordinates, List<@Nullable Instant> times, double distanceMeters, double ascentMeters) {
}
