package de.wegelust.tour;

import de.wegelust.poi.RememberedPoi;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.Waypoint;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What is stored of a tour that has been planned here.
 *
 * @param pois         remembered places, the route does not lead to them
 * @param waypointPois the places that waypoints refer to
 * @param limits       only stored for trips of several days
 * @param speed        average in km/h, null for that of the bike
 */
public record PlannedTour(String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints, List<RememberedPoi> pois,
						  List<RememberedPoi> waypointPois, @Nullable DayLimits limits, @Nullable Double speed, Route route) {
}
