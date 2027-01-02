package de.wegelust.advice;

import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;

/**
 * A place that the rider wants to visit.
 *
 * @param meters distance from the start, null if the route does not lead to it
 */
public record Destination(String id, PoiType type, @Nullable String name, @Nullable String openingHours, Coordinate position, @Nullable Double meters) {
}
