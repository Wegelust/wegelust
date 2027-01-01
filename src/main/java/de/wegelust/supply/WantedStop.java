package de.wegelust.supply;

import de.wegelust.poi.PoiType;

import java.util.Set;

/**
 * Supplies that a round trip should lead to.
 *
 * @param types  one of them is enough
 * @param meters roughly where, from the start
 */
public record WantedStop(Set<PoiType> types, int meters) {
}
