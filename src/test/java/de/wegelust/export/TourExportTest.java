package de.wegelust.export;

import de.wegelust.geo.Coordinate;
import de.wegelust.gpx.Gpx;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.TripDay;
import de.wegelust.routing.Waypoint;
import de.wegelust.tour.Tour;
import de.wegelust.track.TrackPlace;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TourExportTest {

	/** Stays in a hotel, at a named place and at one without a name, and passes a bakery. */
	private static final Tour TRIP = new Tour(1, "Reise", RouteMode.MULTI_DAY, Bike.ROAD, BikeProfile.ROAD_QUIET,
		List.of(new Waypoint(8, 49, null, null), new Waypoint(8.1, 49, null, "hotel", 1), new Waypoint(8.2, 49, null, "bakery"),
			new Waypoint(8.3, 49, "Oma", null, 2), new Waypoint(8.4, 49, null, null, 1), new Waypoint(8.5, 49, null, null)),
		List.of(place("fuel", PoiType.FUEL)), List.of(place("hotel", PoiType.HOTEL), place("bakery", PoiType.BAKERY)),
		List.of(new Coordinate(8, 49), new Coordinate(8.5, 49)), 36_000, 0, null, null,
		List.of(new TripDay(1, 0, 1, 0, 1, 1), new TripDay(2, 1, 2, 0, 3, 2), new TripDay(4, 2, 3, 0, 4, 1), new TripDay(5, 3, 4, 0, 5, 0)),
		List.of());

	private static RememberedPoi place(String id, PoiType type) {
		return new RememberedPoi(id, type, id, null, null, false, false, 8.1, 49);
	}

	@Test
	void namesEachLodging() {
		assertThat(TourExport.lodgingNames(TRIP)).containsExactly("hotel", "Oma", "Übernachtung");
	}

	@Test
	void containsRememberedPlacesAndLodgings() {
		assertThat(Gpx.read(new ByteArrayInputStream(TourExport.toGpx(TRIP))).places())
			.extracting(TrackPlace::name).containsExactly("fuel", "hotel", "Oma", "Übernachtung");
	}
}
