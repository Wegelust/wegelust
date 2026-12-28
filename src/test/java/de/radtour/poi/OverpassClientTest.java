package de.radtour.poi;

import com.sun.net.httpserver.HttpServer;
import de.radtour.RadtourProperties;
import de.radtour.geo.Coordinate;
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
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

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
		 {"type": "way", "id": 4, "center": {"lat": 49, "lon": 8}, "tags": {"tourism": "camp_site"}},
		 {"type": "node", "id": 5, "lat": 49, "lon": 8, "tags": {"tourism": "hotel", "amenity": "fuel"}}]}""";

	private HttpServer server;
	private OverpassClient client;
	private String query = "";

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			query = URLDecoder.decode(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
				StandardCharsets.UTF_8);
			byte[] body = ANSWER.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
		client = new OverpassClient(
			new RadtourProperties(null, null, null, new RadtourProperties.Overpass(url, 1000), null), new JsonMapper());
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
	void readsWebsite() {
		assertThat(client.findNear(LINE, Set.of(PoiType.Category.LODGING), 500)).extracting(PoiProvider.Place::website)
			.containsExactly("https://www.motel.example/de", "https://pension.example", null, null, null);
	}

	@Test
	void findsSupplies() {
		assertThat(client.findNear(LINE, Set.of(PoiType.Category.SUPPLY), 500)).extracting(PoiProvider.Place::type)
			.containsExactly(PoiType.FUEL);
		assertThat(query).contains("shop", "cemetery").doesNotContain("tourism");
	}
}
