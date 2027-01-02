package de.wegelust.geocoding;

import com.sun.net.httpserver.HttpServer;
import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.tuple;

class GeocoderTest {

	private static final Focus KARLSRUHE = new Focus(8.4037, 49.0069, 11.6);

	private static final String STATION = """
		"osm_key": "railway", "osm_value": "station", "type": "house", "name": "Mannheim Hauptbahnhof",
		"street": "Willy-Brandt-Platz", "city": "Mannheim", "postcode": "68161", "country": "Deutschland", "countrycode": "DE\"""";

	private HttpServer server;
	private Geocoder search;
	private final List<String> queries = new CopyOnWriteArrayList<>();

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.start();
		search = new Geocoder(new PhotonClient(new WegelustProperties(null, null, null, null,
			new WegelustProperties.Geocoding(URI.create("http://localhost:" + server.getAddress().getPort()), Path.of("none")),
			null, null, null, null, null, null, null, null, null), JsonMapper.shared()));
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void findsPlaces() {
		respond(hit(8.4694, 49.4792, STATION));

		assertThat(search.search("Hauptbahnhof Mannheim", KARLSRUHE)).containsExactly(new FoundPlace("Mannheim Hauptbahnhof",
			"Willy-Brandt-Platz, Mannheim", "Bahnhof", "Mannheim Hauptbahnhof", 8.4694, 49.4792));
		assertThat(queries).hasSize(2).allSatisfy(query ->
			assertThat(query).contains("q=Hauptbahnhof Mannheim&", "lon=8.4037", "lat=49.0069", "zoom=12", "lang=de", "osm_tag=!railway:platform"));
	}

	@Test
	void textIsNotPartOfTheAddress() {
		respond();

		assertThat(search.search("a&limit=1 {x} 100% ü+", KARLSRUHE)).isEmpty();
		assertThat(queries.getFirst()).startsWith("q=a&limit=1 {x} 100% ü+&");
	}

	@Test
	void knowsAbbreviations() {
		respond();

		search.search("Mannheim Hbf.", KARLSRUHE);

		assertThat(queries.getFirst()).startsWith("q=Mannheim Hauptbahnhof&");
	}

	@Test
	void showsStationAndItsBuildingOnce() {
		respond(hit(8.4694, 49.4792, STATION),
			hit(8.4698, 49.4797, STATION.replace("railway", "building").replace("\"station", "\"train_station").replace("Mannheim Haupt", "Mannheim, Haupt")));

		assertThat(search.search("hauptbahnhof", KARLSRUHE)).hasSize(1);
	}

	@Test
	void houseNumberFindsTheAddressInsteadOfTheShops() {
		String house = "\"type\": \"house\", \"street\": \"Kaiserstraße\", \"housenumber\": \"50\", \"postcode\": \"76133\", "
			+ "\"city\": \"Karlsruhe\", \"countrycode\": \"DE\", \"osm_key\": \"amenity\", \"osm_value\": \"cafe\"";
		respond(hit(8.4070, 49.0099, house + ", \"name\": \"Café Pan\""), hit(8.4067, 49.0096, house + ", \"name\": \"Kanzlei\""));

		assertThat(search.search("Kaiserstraße 50", KARLSRUHE)).containsExactly(
			new FoundPlace("Kaiserstraße 50", "76133 Karlsruhe", "Adresse", "Kaiserstraße 50, Karlsruhe", 8.4070, 49.0099));
		assertThat(search.search("Café Pan", KARLSRUHE)).extracting(FoundPlace::name).containsExactly("Café Pan", "Kanzlei");
	}

	@Test
	void completeNamesComeFirst() {
		respond(hit(8.4, 49.0, "\"type\": \"street\", \"name\": \"Berliner Platz\", \"city\": \"Karlsruhe\", \"countrycode\": \"DE\""),
			hit(13.4, 52.5, "\"type\": \"city\", \"name\": \"Berlin\", \"osm_key\": \"place\", \"osm_value\": \"city\", \"countrycode\": \"DE\""));

		assertThat(search.search("berlin", KARLSRUHE)).extracting(FoundPlace::label).containsExactly("Berlin", "Berliner Platz, Karlsruhe");
	}

	@Test
	void citiesComeBeforeSmallerTownsAndStatesAreMissing() {
		respond(hit(7.1, 46.8, "\"type\": \"state\", \"name\": \"Freiburg\", \"osm_key\": \"place\", \"osm_value\": \"state\""),
			hit(7.16, 46.8, "\"type\": \"city\", \"name\": \"Freiburg\", \"osm_key\": \"place\", \"osm_value\": \"town\", \"country\": \"Schweiz\""),
			hit(7.85, 48.0, "\"type\": \"city\", \"name\": \"Freiburg im Breisgau\", \"osm_key\": \"place\", \"osm_value\": \"city\""));

		assertThat(search.search("Freiburg", KARLSRUHE)).extracting(FoundPlace::name, FoundPlace::details)
			.containsExactly(tuple("Freiburg im Breisgau", ""), tuple("Freiburg", "Schweiz"));
	}

	@Test
	void showsLongStreetsOnceForEachTown() {
		String street = "\"type\": \"street\", \"name\": \"Bahnhofstraße\", \"countrycode\": \"DE\", \"city\": ";
		respond(hit(8.40, 49.0, street + "\"Karlsruhe\""), hit(8.42, 49.0, street + "\"Karlsruhe\""), hit(8.5, 49.1, street + "\"Bruchsal\""));

		assertThat(search.search("bahnhofstr", KARLSRUHE)).extracting(FoundPlace::details).containsExactly("Karlsruhe", "Bruchsal");
	}

	@Test
	void nearestHouseTellsTheAddress() {
		String house = "\"type\": \"house\", \"district\": \"Rüppurr\", \"city\": \"Karlsruhe\", \"postcode\": \"76199\", \"countrycode\": \"DE\"";
		respond(hit(8.42, 49.0, house + ", \"name\": \"Denkmal\""),
			hit(8.42, 49.0, house + ", \"name\": \"Bäcker\", \"street\": \"Hauptstraße\", \"housenumber\": \"7\""));

		Address address = search.findAddress(new Coordinate(8.4201, 49.0001)).orElseThrow();

		assertThat(address.text()).isEqualTo("Hauptstraße 7, Karlsruhe");
		assertThat(address.street()).extracting(FoundPlace::name, FoundPlace::details, FoundPlace::label)
			.containsExactly("Hauptstraße", "Rüppurr, Karlsruhe", "Hauptstraße, Karlsruhe");
		assertThat(queries).singleElement().asString().contains("lon=8.4201", "lat=49.0001", "layer=house");
	}

	@Test
	void withoutAHouseTheStreetIsEnough() {
		respond(hit(8.42, 49.0, "\"type\": \"street\", \"name\": \"Waldweg\", \"city\": \"Karlsruhe\", \"countrycode\": \"DE\""));

		assertThat(search.findAddress(new Coordinate(8.4201, 49.0001))).get().extracting(Address::text).isEqualTo("Waldweg, Karlsruhe");
		assertThat(queries).hasSize(2).last().asString().contains("layer=street");
	}

	@Test
	void tellsTheRegionOfAPlace() {
		respond(hit(7.75, 48.58, "\"type\": \"street\", \"name\": \"Quai\", \"city\": \"Straßburg\", \"county\": \"Unterelsass\", \"state\": \"Groß-Osten\", \"countrycode\": \"FR\""));

		assertThat(search.findRegion(new Coordinate(7.7501, 48.5801)))
			.contains(new AdministrativeRegion("FR", "Groß-Osten", "Unterelsass", "Straßburg"));
	}

	@Test
	void readsCoordinates() {
		for (String text : List.of("49.4797, 8.4699", "49.4797 8.4699", "49,4797; 8,4699", "49,4797, 8,4699", " 49.4797° N, 8.4699° E ", "49.4797,8.4699")) {
			assertThat(search.search(text, KARLSRUHE)).as(text)
				.containsExactly(new FoundPlace("49.47970, 8.46990", "", "Koordinaten", "49.47970, 8.46990", 8.4699, 49.4797));
		}
		assertThat(Coordinates.parse("33.5 S 70.6 W")).get().extracting(FoundPlace::lat, FoundPlace::lon).containsExactly(-33.5, -70.6);
		assertThat(Coordinates.parse("95.5, 8.4")).isEmpty();
		assertThat(Coordinates.parse("76137 12")).isEmpty();
		assertThat(queries).isEmpty();
	}

	@Test
	void failsWithoutPhoton() {
		server.stop(0);

		assertThatExceptionOfType(GeocodingException.class).isThrownBy(() -> search.search("Mannheim", KARLSRUHE));
		assertThat(search.dataFrom()).isEmpty();
		assertThat(search.isOutdated()).isFalse();
	}

	@Test
	void failsIfPhotonFails() {
		server.createContext("/", exchange -> {
			exchange.sendResponseHeaders(500, -1);
			exchange.close();
		});

		assertThatExceptionOfType(GeocodingException.class).isThrownBy(() -> search.search("Mannheim", KARLSRUHE));
	}

	@Test
	void tellsHowOldTheDataIs() {
		Instant old = Instant.now().minus(Duration.ofDays(70));
		respondWith("{\"status\": \"Ok\", \"import_date\": \"" + old + "\"}");

		assertThat(search.dataFrom()).contains(old);
		assertThat(search.isOutdated()).isTrue();
	}

	private static String hit(double lon, double lat, String properties) {
		return "{\"geometry\": {\"coordinates\": [" + lon + ", " + lat + "]}, \"properties\": {" + properties + "}}";
	}

	private void respond(String... hits) {
		respondWith("{\"features\": [" + String.join(",", hits) + "]}");
	}

	private void respondWith(String body) {
		server.createContext("/", exchange -> {
			queries.add(exchange.getRequestURI().getQuery());
			byte[] content = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, content.length);
			exchange.getResponseBody().write(content);
			exchange.close();
		});
	}
}
