package de.wegelust.supply;

import de.wegelust.poi.PoiType;

import java.util.Set;

/**
 * Which supplies there should be on each day of a trip.
 *
 * @param maxGapMeters longest acceptable distance without supplies
 */
public record Supply(Set<PoiType> types, int maxDistanceMeters, int maxGapMeters) {
}
