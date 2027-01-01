package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import de.wegelust.track.TrackPlace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PoiPlacesTest {

	@ParameterizedTest
	@EnumSource
	void exportedPlacesStayTheSame(PoiType type) {
		RememberedPoi named = new RememberedPoi("gpx/1", type, "Name", "Mo-Fr 06:00-18:00, Sa 07:00-12:00",
			"https://ort.example", false, false, 8, 49);
		RememberedPoi unnamed = new RememberedPoi("gpx/2", type, null, null, null, false, false, 8, 49);

		assertThat(PoiPlaces.toPois(List.of(PoiPlaces.toPlace(named), PoiPlaces.toPlace(unnamed))))
			.containsExactly(named, unnamed);
	}

	@Test
	void recognizesSymbolsAndIgnoresUnsafeLinks() {
		Coordinate position = new Coordinate(8, 49);

		assertThat(PoiPlaces.toPois(List.of(
			new TrackPlace("Zelten", "Am See", "Campground", "javascript:alert(1)", position),
			new TrackPlace("Gipfel", null, "Summit", null, position)))).containsExactly(
			new RememberedPoi("gpx/1", PoiType.CAMP_SITE, "Zelten", null, null, false, false, 8, 49),
			new RememberedPoi("gpx/2", PoiType.OTHER, "Gipfel", null, null, false, false, 8, 49));
	}

	/** Files that have been exported before the type got another name. */
	@Test
	void recognizesOldNames() {
		Coordinate position = new Coordinate(8, 49);
		assertThat(PoiPlaces.toPois(List.of(new TrackPlace("Ort", "Ort, Mo-Fr", "Flag, Blue", null, position))))
			.containsExactly(new RememberedPoi("gpx/1", PoiType.OTHER, null, "Mo-Fr", null, false, false, 8, 49));
	}
}
