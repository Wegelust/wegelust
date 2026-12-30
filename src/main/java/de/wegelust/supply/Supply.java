package de.wegelust.supply;

import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * Which supplies there should be on the way.
 *
 * @param maxGapMeters longest acceptable distance without supplies, null if it does not matter
 * @param halfway      whether there should be supplies around the middle of the tour
 */
public record Supply(Set<PoiType> types, int maxDistanceMeters, @Nullable Integer maxGapMeters, boolean halfway) {
}
