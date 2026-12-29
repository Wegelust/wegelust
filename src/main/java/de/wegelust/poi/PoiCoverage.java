package de.wegelust.poi;

import de.wegelust.geo.Coordinate;

/** Knows for which areas there are places at all. Elsewhere nothing found does not mean that there is nothing. */
public interface PoiCoverage {

	boolean covers(Coordinate point);
}
