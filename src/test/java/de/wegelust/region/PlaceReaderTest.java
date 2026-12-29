package de.wegelust.region;

import de.wegelust.poi.PoiProvider.Place;
import de.wegelust.poi.PoiType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlaceReaderTest {

	private final PlaceReader reader = new PlaceReader(new JsonMapper());

	private final List<String> closed = new ArrayList<>();

	private List<Place> read(String feature) {
		List<Place> places = new ArrayList<>();
		reader.read(feature, places::add, closed::add);
		return places;
	}

	@Test
	void knowsWhatIsOutOfUse() {
		String feature = """
			{"type":"Feature","geometry":{"type":"Point","coordinates":[8,49]},"properties":{"@type":"node","@id":7,%s}}""";
		assertThat(read(feature.formatted("\"disused:shop\":\"supermarket\""))).isEmpty();
		assertThat(read(feature.formatted("\"disused:amenity\":\"restaurant\",\"tourism\":\"hotel\""))).hasSize(1);
		assertThat(closed).containsExactly("node/7");
	}

	@Test
	void readsAPoint() {
		assertThat(read("""
			{"type":"Feature","geometry":{"type":"Point","coordinates":[8.4,49.0]},"properties":{"@type":"node","@id":123,
			 "shop":"bakery","name":"Backstube","opening_hours":"Mo-Sa 06:00-18:00","website":"backstube.example"}}"""))
			.singleElement().satisfies(place -> {
				assertThat(place.id()).isEqualTo("node/123");
				assertThat(place.type()).isEqualTo(PoiType.BAKERY);
				assertThat(place.name()).isEqualTo("Backstube");
				assertThat(place.openingHours()).isEqualTo("Mo-Sa 06:00-18:00");
				assertThat(place.website()).isEqualTo("https://backstube.example");
				assertThat(place.position().lon()).isEqualTo(8.4);
				assertThat(place.radius()).isZero();
			});
	}

	@Test
	void readsAnArea() {
		assertThat(read("""
			{"type":"Feature","geometry":{"type":"MultiPolygon","coordinates":[[[[7.999,48.999],[8.001,48.999],[8.001,49.001],[7.999,48.999]]]]},
			 "properties":{"@type":"relation","@id":4,"landuse":"cemetery"}}"""))
			.singleElement().satisfies(place -> {
				assertThat(place.id()).isEqualTo("relation/4");
				assertThat(place.position().lat()).isEqualTo(49);
				assertThat(place.radius()).isBetween(100.0, 150.0);
			});
	}

	@Test
	void aFuelStationWithAHotelIsBoth() {
		assertThat(read("""
			{"type":"Feature","geometry":{"type":"Point","coordinates":[8,49]},
			 "properties":{"@type":"node","@id":5,"amenity":"fuel","tourism":"hotel"}}"""))
			.extracting(Place::type).containsExactly(PoiType.FUEL, PoiType.HOTEL);
	}

	@Test
	void ignoresWhatIsNoPlace() {
		assertThat(read("""
			{"type":"Feature","geometry":{"type":"Point","coordinates":[8,49]},
			 "properties":{"@type":"node","@id":6,"amenity":"restaurant","name":"Zur Linde"}}""")).isEmpty();
	}
}
