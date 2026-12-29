package de.wegelust.poi;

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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OverpassClientTest {

	private static final List<Coordinate> LINE = List.of(new Coordinate(8, 49), new Coordinate(8, 49.1));

	private static final String ANSWER = """
		{"elements": [
		 {"type": "node", "id": 1, "lat": 49, "lon": 8, "tags": {"tourism": "motel",
		  "website": "www.motel.example/de; www.motel.example/en"}},
		 {"type": "node", "id": 2, "lat": 49, "lon": 8, "tags": {"tourism": "guest_house",
		  "contact:website": "https://pension.example"}},
		 {"type": "node", "id": 3, "lat": 49, "lon": 8, "tags": {"tourism": "hostel",
		  "website": "javascript:alert(1)"}},
		 {"type": "way", "id": 4, "bounds": {"minlat": 48.999, "minlon": 7.999, "maxlat": 49.001, "maxlon": 8.001}, "tags": {"tourism": "camp_site"}},
		 {"type": "node", "id": 5, "lat": 49, "lon": 8, "tags": {"tourism": "hotel", "amenity": "fuel"}}]}""";

	private HttpServer server;
	private OverpassClient client;
	private String query = "";
	private int requests;
	private String answer = ANSWER;

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			requests++;
			query = URLDecoder.decode(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
				StandardCharsets.UTF_8);
			byte[] body = answer.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		client = newClient();
	}

	private OverpassClient newClient() {
		URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
		return new OverpassClient(
			new WegelustProperties(null, null, null, new WegelustProperties.Overpass(url, 1000), null, null, null), new JsonMapper());
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
	}

	@Test
	void findsLodgings() {
		assertThat(client.findNear(LINE, Set.of(PoiType.Category.LODGING), 500)).extracting(PoiProvider.Place::type)
			.containsExactly(PoiType.HOTEL, PoiType.GUEST_HOUSE, PoiType.HOSTEL, PoiType.CAMP_SITE, PoiType.HOTEL);
		assertThat(query).contains("tourism").doesNotContain("shop", "cemetery");
	}

	@Test
	void requestsNothingTwice() {
		client.findNear(LINE, Set.of(PoiType.Category.SUPPLY), 500);
		client.findNear(List.of(new Coordinate(8.01, 49.01), new Coordinate(8.01, 49.09)), Set.of(PoiType.Category.SUPPLY), 300);
		assertThat(requests).isEqualTo(1);

		client.findNear(List.of(new Coordinate(8.01, 49.01), new Coordinate(8.01, 49.5)), Set.of(PoiType.Category.SUPPLY), 300);
		assertThat(requests).isEqualTo(2);
		assertThat(query).contains("49.50").doesNotContain("(49.00");
	}

	@Test
	void knowsHowLargeAreasAre() {
		assertThat(client.findNear(LINE, Set.of(PoiType.Category.LODGING), 500)).extracting(PoiProvider.Place::radius)
			.satisfiesExactly(node -> assertThat(node).isZero(), node -> assertThat(node).isZero(),
				node -> assertThat(node).isZero(), way -> assertThat(way).isBetween(100.0, 150.0), node -> assertThat(node).isZero());
	}

	@Test
	void explainsRejectedConnections() {
		OverpassClient unreachable = newClient();
		server.stop(0);
		assertThatThrownBy(() -> unreachable.findNear(LINE, Set.of(PoiType.Category.SUPPLY), 500))
			.isInstanceOf(PoiException.class).hasMessage("Der Overpass-Server, von dem die Daten kommen, "
				+ "nimmt gerade keine Anfragen an, vermutlich waren es zu viele. Versuche es später noch einmal.");
	}

	@Test
	void readsWebsite() {
		assertThat(client.findNear(LINE, Set.of(PoiType.Category.LODGING), 500)).extracting(PoiProvider.Place::website)
			.containsExactly("https://www.motel.example/de", "https://pension.example", null, null, null);
	}

	@Test
	void findsSupplies() {
		assertThat(client.findNear(LINE, Set.of(PoiType.Category.SUPPLY), 500)).extracting(PoiProvider.Place::type)
			.containsExactly(PoiType.FUEL);
		assertThat(query).contains("shop", "cemetery", "alpine_hut", "drinking_water").doesNotContain("hotel");
	}

	@Test
	void findsShops() {
		assertThat(suppliesTagged("""
			{"shop": "supermarket"}""", """
			{"shop": "convenience", "name": "7-Eleven"}""", """
			{"shop": "bakery"}""", """
			{"shop": "kiosk"}""")).containsExactly(PoiType.SUPERMARKET, PoiType.CONVENIENCE, PoiType.BAKERY);
	}

	@Test
	void findsHutsWithFood() {
		assertThat(suppliesTagged("""
			{"tourism": "alpine_hut", "name": "Purtschellerhaus"}""", """
			{"amenity": "restaurant", "name": "Schwaitlalm"}""", """
			{"amenity": "restaurant", "name": "SKIHÜTTE Schwand"}""", """
			{"amenity": "cafe", "name": "Jausenstation Mühlbach"}"""))
			.containsExactly(PoiType.HUT, PoiType.HUT, PoiType.HUT, PoiType.HUT);
		assertThat(suppliesTagged("""
			{"tourism": "wilderness_hut", "name": "Biwakhütte"}""", """
			{"tourism": "alpine_hut", "access": "private"}""", """
			{"amenity": "restaurant", "name": "Alpenblick"}""", """
			{"amenity": "restaurant", "name": "Zur Palm"}""")).isEmpty();
	}

	@Test
	void findsOnlyWaterThatIsDrinkableForEveryone() {
		assertThat(suppliesTagged("""
			{"amenity": "drinking_water"}""", """
			{"amenity": "fountain", "drinking_water": "yes"}""", """
			{"natural": "spring", "drinking_water": "yes"}""", """
			{"man_made": "water_tap", "drinking_water": "yes"}"""))
			.containsExactly(PoiType.DRINKING_WATER, PoiType.DRINKING_WATER, PoiType.DRINKING_WATER, PoiType.DRINKING_WATER);
		assertThat(suppliesTagged("""
			{"amenity": "fountain"}""", """
			{"amenity": "drinking_water", "drinking_water": "no"}""", """
			{"amenity": "drinking_water", "access": "customers"}""", """
			{"tourism": "camp_site", "drinking_water": "yes"}""")).isEmpty();
	}

	/** The types of the places with these tags. */
	private List<PoiType> suppliesTagged(String... tags) {
		answer = Arrays.stream(tags)
			.map(tag -> "{\"type\": \"node\", \"id\": %d, \"lat\": 49, \"lon\": 8, \"tags\": %s}".formatted(tag.hashCode(), tag))
			.collect(Collectors.joining(",", "{\"elements\": [", "]}"));
		// another client for each answer, because they are cached
		return newClient().findNear(LINE, Set.of(PoiType.Category.SUPPLY), 500).stream()
			.map(PoiProvider.Place::type).toList();
	}
}
