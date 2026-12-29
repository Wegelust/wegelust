package de.wegelust.analysis;

/**
 * A part of a route that is about equally steep.
 *
 * @param fromMeters distance from the start of the route
 * @param toMeters   distance from the start of the route
 * @param level      0 is flat or downhill, 1 to 3 are uphill, the higher the steeper
 */
public record Slope(double fromMeters, double toMeters, int level) {
}
