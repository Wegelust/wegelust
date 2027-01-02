package de.wegelust.routing;

import com.sun.net.httpserver.HttpServer;
import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class BRouterClientTest {

	private static final Coordinate FROM = new Coordinate(8.4037, 49.0069);
	private static final Coordinate TO = new Coordinate(8.4758, 49.4839);

	private HttpServer server;
	private BRouterClient client;
	private volatile String query;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.start();
		client = new BRouterClient(new WegelustProperties(null, null, null,
			new WegelustProperties.Brouter(URI.create("http://localhost:" + server.getAddress().getPort()), null, 1), null, null, null, null, null, null, null, null, null, null),
			JsonMapper.shared());
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void readsRoute() {
		respond(200, """
			{"type": "FeatureCollection", "features": [{"type": "Feature",
			  "properties": {"track-length": "6427", "filtered ascend": "7"},
			  "geometry": {"type": "LineString", "coordinates": [[8.403834, 49.006925, 115.0], [8.47582, 49.483901, 122.0]]}}]}""");

		RoutingProvider.Leg leg = client.route(FROM, TO, BikeProfile.ROAD_QUIET);

		assertThat(leg.ascentMeters()).isEqualTo(7);
		assertThat(leg.coordinates()).containsExactly(
			new Coordinate(8.403834, 49.006925, 115.0), new Coordinate(8.47582, 49.483901, 122.0));
		assertThat(query).contains("lonlats=8.403700,49.006900|8.475800,49.483900", "profile=fastbike-lowtraffic");
	}

	@Test
	void readsSurfaces() {
		respond(200, """
			{"features": [{"properties": {"messages": [
			  ["Longitude", "Latitude", "Elevation", "Distance", "WayTags"],
			  ["8000000", "49010000", "100", "1112", "highway=residential surface=asphalt smoothness=good"],
			  ["8000000", "49020000", "100", "1112", "highway=cycleway cycleway:surface=sett surface=concrete"],
			  ["8000000", "49030000", "100", "1112", "highway=track cycleway:surface=asphalt"],
			  ["8000000", "49050000", "100", "2224", "highway=track surface=fine_gravel"]]},
			 "geometry": {"coordinates": [[8, 49], [8, 49.01], [8, 49.02], [8, 49.03], [8, 49.04], [8, 49.05]]}}]}""");

		RoutingProvider.Leg leg = client.route(FROM, TO, BikeProfile.GRAVEL_FAST);

		assertThat(leg.surfaces()).extracting(SurfaceSection::surface)
			.containsExactly(Surface.ASPHALT, Surface.UNKNOWN, Surface.FINE_GRAVEL);
		assertThat(leg.surfaces()).extracting(section -> Math.round(section.toMeters() / 100)).containsExactly(22L, 33L, 56L);
		assertThat(leg.surfaces().getLast().toMeters()).isEqualTo(Geo.length(leg.coordinates()));
	}

	@Test
	void readsDifficultyOfTrails() {
		respond(200, """
			{"features": [{"properties": {"messages": [
			  ["Longitude", "Latitude", "Elevation", "Distance", "WayTags"],
			  ["8000000", "49010000", "100", "1112", "highway=path surface=ground mtb:scale=2-"],
			  ["8000000", "49020000", "100", "1112", "highway=path surface=ground mtb:scale:uphill=3"],
			  ["8000000", "49030000", "100", "1112", "highway=path surface=asphalt"],
			  ["8000000", "49040000", "100", "1112", "highway=track surface=ground mtb:scale=0"],
			  ["8000000", "49050000", "100", "1112", "highway=track surface=ground mtb:scale=unknown"]]},
			 "geometry": {"coordinates": [[8, 49], [8, 49.01], [8, 49.02], [8, 49.03], [8, 49.04], [8, 49.05]]}}]}""");

		assertThat(client.route(FROM, TO, BikeProfile.MTB_MEDIUM).surfaces()).extracting(SurfaceSection::trail)
			.containsExactly(Trail.S2, Trail.UNKNOWN, null, Trail.S0, Trail.UNKNOWN);
	}

	@Test
	void prefersUnpavedWaysForGravel() {
		respond(200, """
			{"features": [{"properties": {}, "geometry": {"coordinates": [[8.4, 49.0], [8.5, 49.0]]}}]}""");

		client.route(FROM, TO, BikeProfile.GRAVEL_UNPAVED);
		assertThat(query).endsWith("&profile=gravel&profile:prefer_unpaved_paths=1");

		client.route(FROM, TO, BikeProfile.GRAVEL_FAST);
		assertThat(query).endsWith("&profile=gravel");
	}

	@Test
	void limitsTheDifficultyOfTrails() {
		respond(200, """
			{"features": [{"properties": {}, "geometry": {"coordinates": [[8.4, 49.0], [8.5, 49.0]]}}]}""");

		client.route(FROM, TO, BikeProfile.MTB_EASY);
		assertThat(query).endsWith("&profile=wegelust-mtb&profile:max_scale=1");

		client.route(FROM, TO, BikeProfile.MTB_ANY);
		assertThat(query).endsWith("&profile=wegelust-mtb&profile:max_scale=6&profile:ignore_rules=1");
	}

	@Test
	void namesMissingSegment() {
		respond(400, "datafile E0_N45.rd5 not found\n");

		assertThatExceptionOfType(RoutingException.class)
			.isThrownBy(() -> client.route(FROM, TO, BikeProfile.GRAVEL_FAST))
			.withMessageEndingWith("Der Admin kann die Kachel E0_N45 ergänzen.")
			.matches(e -> !e.isServiceUnavailable());
	}

	@Test
	void reportsUnavailableServer() {
		server.stop(0);

		assertThatExceptionOfType(RoutingException.class)
			.isThrownBy(() -> client.route(FROM, TO, BikeProfile.GRAVEL_FAST))
			.matches(RoutingException::isServiceUnavailable);
	}

	@Test
	void missingProfileIsNoMissingWay() {
		respond(500, "");

		assertThatExceptionOfType(RoutingException.class)
			.isThrownBy(() -> client.route(FROM, TO, BikeProfile.MTB_EASY))
			.matches(RoutingException::isServiceUnavailable);
	}

	private void respond(int status, String body) {
		server.createContext("/brouter", exchange -> {
			query = exchange.getRequestURI().getQuery();
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
	}
}
