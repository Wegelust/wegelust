package de.wegelust.gpx;

import de.wegelust.geo.Coordinate;
import de.wegelust.highlight.Highlight;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PoiPlacesTest {

	@ParameterizedTest
	@EnumSource
	void exportedPlacesStayTheSame(PoiType type) {
		RememberedPoi named = new RememberedPoi("gpx/1", type, "Name", "Mo-Fr 06:00-18:00, Sa 07:00-12:00",
			"https://ort.example", 8, 49);
		RememberedPoi unnamed = new RememberedPoi("gpx/2", type, null, null, null, 8, 49);

		assertThat(PoiPlaces.toPois(List.of(PoiPlaces.toPlace(named), PoiPlaces.toPlace(unnamed))))
			.containsExactly(named, unnamed);
	}

	@Test
	void recognizesSymbolsAndIgnoresUnsafeLinks() {
		Coordinate position = new Coordinate(8, 49);

		assertThat(PoiPlaces.toPois(List.of(
			new GpxPlace("Zelten", "Am See", "Campground", "javascript:alert(1)", position),
			new GpxPlace("Gipfel", null, "Summit", null, position)))).containsExactly(
			new RememberedPoi("gpx/1", PoiType.CAMP_SITE, "Zelten", null, null, 8, 49),
			new RememberedPoi("gpx/2", PoiType.OTHER, "Gipfel", null, null, 8, 49));
	}

	@ParameterizedTest
	@EnumSource
	void exportedHighlightsStayTheSame(PoiType type) {
		Highlight shop = new Highlight("highlight/gpx/1", "Bester Kuchen", type, 8, 49);
		Highlight view = new Highlight("highlight/gpx/2", "Aussicht", null, 8, 49);
		byte[] file = Gpx.write("Tour", List.of(new Coordinate(8, 49), new Coordinate(8, 49.1)),
			List.of(PoiPlaces.toPlace(shop), PoiPlaces.toPlace(view)));

		List<GpxPlace> places = Gpx.read(new ByteArrayInputStream(file)).places();
		assertThat(PoiPlaces.toHighlights(places)).containsExactly(shop, view);
		assertThat(PoiPlaces.toPois(places)).isEmpty();
	}

	/** Files that have been exported before the type got another name. */
	@Test
	void recognizesOldNames() {
		Coordinate position = new Coordinate(8, 49);
		assertThat(PoiPlaces.toPois(List.of(new GpxPlace("Ort", "Ort, Mo-Fr", "Flag, Blue", null, position))))
			.containsExactly(new RememberedPoi("gpx/1", PoiType.OTHER, null, "Mo-Fr", null, 8, 49));
	}
}
