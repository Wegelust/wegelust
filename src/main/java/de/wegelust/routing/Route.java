package de.wegelust.routing;

import de.wegelust.geo.Coordinate;

import java.util.List;

/**
 * @param waypointDistances distance from the start for each waypoint. A round trip has one more entry than
 *                          waypoints, because it ends at the first one again.
 * @param legAscents        ascent in meters from each waypoint to the next one
 * @param surfaces          of the whole route, or empty if they are not known
 */
public record Route(List<Coordinate> coordinates, double distanceMeters, double ascentMeters,
					List<Double> waypointDistances, List<Double> legAscents,
					List<SurfaceSection> surfaces) {
}
