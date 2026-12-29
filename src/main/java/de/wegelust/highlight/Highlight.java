package de.wegelust.highlight;

import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;

/**
 * A point that a user recommends.
 *
 * @param id      unique among the highlights of a tour or recording
 * @param poiType what it is besides a highlight, null if that is not known
 */
public record Highlight(String id, String name, @Nullable PoiType poiType, double lon, double lat) {
}
