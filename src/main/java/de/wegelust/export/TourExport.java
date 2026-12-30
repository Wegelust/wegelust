package de.wegelust.export;

import de.wegelust.fit.FitCourse;
import de.wegelust.gpx.Gpx;
import de.wegelust.poi.PoiPlaces;
import de.wegelust.routing.Waypoint;
import de.wegelust.tour.Tour;
import de.wegelust.track.TrackPlace;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

/** Tours as files for navigation devices, with their remembered places and where a trip stays overnight. */
public final class TourExport {

	private TourExport() {
	}

	public static byte[] toGpx(Tour tour) {
		return Gpx.write(tour.name(), tour.coordinates(), places(tour));
	}

	/**
	 * A course for Garmin devices.
	 *
	 * @param speed average in km/h
	 */
	public static byte[] toFit(Tour tour, double speed, Instant createdAt) {
		return FitCourse.write(tour.name(), tour.coordinates(), places(tour), speed, createdAt);
	}

	/** The names of the lodgings of a trip, one for each stay. */
	public static List<String> lodgingNames(Tour tour) {
		return lodgings(tour).map(TrackPlace::name).toList();
	}

	private static List<TrackPlace> places(Tour tour) {
		return Stream.concat(tour.pois().stream().map(PoiPlaces::toPlace), lodgings(tour)).toList();
	}

	private static Stream<TrackPlace> lodgings(Tour tour) {
		return tour.days().stream().filter(day -> day.nights() > 0).map(day -> {
			Waypoint waypoint = tour.waypoints().get(day.waypoint());
			return tour.waypointPois().stream().filter(poi -> poi.id().equals(waypoint.poiId())).findFirst()
				.map(PoiPlaces::toPlace)
				.orElseGet(() -> new TrackPlace(waypoint.label() == null ? "Übernachtung" : waypoint.label(), null, "Lodging",
					null, waypoint.toCoordinate()));
		});
	}
}
