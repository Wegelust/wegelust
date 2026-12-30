package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.TripDay;
import de.wegelust.routing.Waypoint;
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
 * @param surfaces     what the ways are made of, null if that still has to be found, empty if that is not possible
 */
public record Tour(long id, String name, RouteMode mode, Bike bike, @Nullable BikeProfile profile,
				   List<Waypoint> waypoints, List<RememberedPoi> pois, List<RememberedPoi> waypointPois, List<Coordinate> coordinates,
				   double distanceMeters, double ascentMeters, @Nullable DayLimits limits, @Nullable Double speed,
				   List<TripDay> days, @Nullable List<SurfaceSection> surfaces) {

	/** Also for rides, both can be renamed in the same way. */
	public static final int MAX_NAME_LENGTH = 200;
}
