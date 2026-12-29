package de.radtour.tour;

import de.radtour.geo.Coordinate;
import de.radtour.poi.RememberedPoi;
import de.radtour.routing.Bike;
import de.radtour.routing.BikeProfile;
import de.radtour.routing.DayLimits;
import de.radtour.routing.RouteMode;
import de.radtour.routing.TripDay;
import de.radtour.routing.Waypoint;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A planned route.
 *
 * @param profile      null if the route was imported
 * @param pois         remembered places, the route does not lead to them
 * @param waypointPois the places that waypoints refer to
 * @param limits       null unless it is a trip of several days
 * @param speed        average in km/h including climbs, null for the usual one of the bike
 * @param days         empty unless it is a trip of several days
 */
public record Tour(long id, String name, RouteMode mode, Bike bike, @Nullable BikeProfile profile,
				   List<Waypoint> waypoints, List<RememberedPoi> pois, List<RememberedPoi> waypointPois, List<Coordinate> coordinates,
				   double distanceMeters, double ascentMeters, @Nullable DayLimits limits, @Nullable Double speed,
				   List<TripDay> days) {
}
