package de.radtour.gpx;

import de.radtour.geo.Coordinate;
import org.jspecify.annotations.Nullable;

/**
 * A place that is independent of the track, called waypoint in GPX. Navigation devices show it, but do not lead to it.
 *
 * @param symbol name of a symbol that Garmin devices know
 */
public record GpxPlace(String name, @Nullable String description, String symbol, Coordinate position) {
}
