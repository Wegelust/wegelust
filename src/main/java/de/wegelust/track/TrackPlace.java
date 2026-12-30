package de.wegelust.track;

import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

/**
 * A place that is independent of the track, called waypoint in GPX. Navigation devices show it, but do not lead to it.
 *
 * @param symbol  name of a symbol, Wegelust writes those that Garmin devices know
 * @param website link of the place, files may contain anything here
 */
public record TrackPlace(@Nullable String name, @Nullable String description, @Nullable String symbol,
					   @Nullable String website, Coordinate position) {
}
