package de.radtour.tour;

import de.radtour.geo.Coordinate;
import de.radtour.poi.RememberedPoi;
import de.radtour.routing.BikeProfile;
import de.radtour.routing.RouteMode;
import de.radtour.routing.Waypoint;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A planned route.
 *
 * @param pois remembered places, the route does not lead to them
 */
public record Tour(long id, String name, RouteMode mode, @Nullable BikeProfile profile, List<Waypoint> waypoints,
				   List<RememberedPoi> pois, List<Coordinate> coordinates, double distanceMeters, double ascentMeters) {
}
