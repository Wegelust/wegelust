package de.wegelust.routing;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Component
class BRouterClient implements RoutingProvider {

	private static final Logger LOG = LoggerFactory.getLogger(BRouterClient.class);

	private final RestClient client;
	private final JsonMapper mapper;

	BRouterClient(WegelustProperties properties, JsonMapper mapper) {
		HttpClient httpClient = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(3))
			.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(Duration.ofSeconds(70));
		this.client = RestClient.builder()
			.baseUrl(properties.brouter().url().toString())
			.requestFactory(requestFactory)
			.build();
		this.mapper = mapper;
	}

	@Override
	public Leg route(Coordinate from, Coordinate to, BikeProfile profile) {
		String lonlats = String.format(Locale.ROOT, "%.6f,%.6f|%.6f,%.6f", from.lon(), from.lat(), to.lon(), to.lat());
		try {
			String body = client.get()
				.uri("/brouter?lonlats={lonlats}&alternativeidx=0&format=geojson&" + profileParameters(profile), lonlats)
				.retrieve()
				.body(String.class);
			return parse(body);
		} catch (RestClientResponseException e) {
			String error = e.getResponseBodyAsString();
			// it explains why there is no route, but not that it failed, for example because the profile is missing
			if (e.getStatusCode().is5xxServerError() && error.isBlank()) {
				throw unavailable(e);
			}
			throw translate(error);
		} catch (RestClientException e) {
			throw unavailable(e);
		}
	}

	private static RoutingException unavailable(RestClientException e) {
		LOG.warn("BRouter does not answer: {}", e.getClass().getSimpleName());
		return RoutingException.unavailable(
			"Die Berechnung von Routen ist gerade nicht erreichbar. Versuche es in ein paar Minuten noch einmal.", e);
	}

	/** Settings of a BRouter profile can be overridden with parameters named profile:setting. */
	private static String profileParameters(BikeProfile profile) {
		return switch (profile) {
			case ROAD_QUIET -> "profile=fastbike-lowtraffic";
			case ROAD_FAST -> "profile=fastbike";
			case GRAVEL_UNPAVED -> "profile=gravel&profile:prefer_unpaved_paths=1";
			case GRAVEL_FAST -> "profile=gravel";
			// see docker/brouter/wegelust-mtb.brf
			case MTB_EASY -> "profile=wegelust-mtb&profile:max_scale=1";
			case MTB_MEDIUM -> "profile=wegelust-mtb&profile:max_scale=2";
			case MTB_HARD -> "profile=wegelust-mtb&profile:max_scale=3";
			case MTB_ANY -> "profile=wegelust-mtb&profile:max_scale=6&profile:ignore_rules=1";
		};
	}

	private Leg parse(String body) {
		if (body == null) {
			throw translate("");
		}
		JsonNode feature;
		try {
			feature = mapper.readTree(body).path("features").path(0);
		} catch (JacksonException e) {
			// errors are plain text
			throw translate(body);
		}
		List<Coordinate> coordinates = new ArrayList<>();
		for (JsonNode node : feature.path("geometry").path("coordinates")) {
			coordinates.add(new Coordinate(node.get(0).asDouble(), node.get(1).asDouble(),
				node.size() > 2 ? node.get(2).asDouble() : null));
		}
		if (coordinates.isEmpty()) {
			throw translate("");
		}
		double ascent = Double.parseDouble(feature.path("properties").path("filtered ascend").asString("0"));
		return new Leg(coordinates, ascent, surfaces(feature.path("properties").path("messages"), coordinates));
	}

	/**
	 * The first row of the messages contains the names of the columns. Each other one describes the way that ends at its
	 * position, which is one of the coordinates.
	 */
	private static List<SurfaceSection> surfaces(JsonNode messages, List<Coordinate> coordinates) {
		List<String> columns = new ArrayList<>();
		messages.path(0).forEach(column -> columns.add(column.asString()));
		int lon = columns.indexOf("Longitude");
		int lat = columns.indexOf("Latitude");
		int tags = columns.indexOf("WayTags");
		if (lon == -1 || lat == -1 || tags == -1) {
			return List.of();
		}
		double[] distances = Geo.cumulativeDistances(coordinates);
		List<SurfaceSection> sections = new ArrayList<>();
		int from = 0;
		for (int row = 1; row < messages.size(); row++) {
			JsonNode message = messages.get(row);
			int to = from;
			while (to < distances.length && !isAt(coordinates.get(to), message.path(lon).asLong(), message.path(lat).asLong())) {
				to++;
			}
			if (to < distances.length) {
				sections.add(section(message.path(tags).asString(), distances[from], distances[to]));
				from = to;
			}
		}
		sections.add(new SurfaceSection(Surface.UNKNOWN, distances[from], distances[distances.length - 1]));
		return SurfaceSection.join(sections);
	}

	/** The messages contain millionths of a degree. */
	private static boolean isAt(Coordinate coordinate, long lon, long lat) {
		return Math.round(coordinate.lon() * 1e6) == lon && Math.round(coordinate.lat() * 1e6) == lat;
	}

	private static SurfaceSection section(String tags, double from, double to) {
		Surface surface = Surface.of(value(tags, "surface"));
		boolean path = "path".equals(value(tags, "highway")) && !surface.isPaved();
		return new SurfaceSection(surface, Trail.of(value(tags, "mtb:scale"), path), from, to);
	}

	private static @Nullable String value(String tags, String key) {
		return Arrays.stream(tags.split(" "))
			.filter(tag -> tag.startsWith(key + "="))
			.map(tag -> tag.substring(key.length() + 1))
			.findFirst().orElse(null);
	}

	private static RoutingException translate(String error) {
		// Without numbers, because they may be the coordinates of somebody.
		LOG.info("BRouter found no route: {}", error.strip().lines().findFirst().orElse("").replaceAll("[\\d.,]*\\d", "#"));
		if (error.contains("datafile") && error.contains("not found")) {
			String segment = error.replaceAll("(?s).*datafile (\\S+)\\.rd5 not found.*", "$1").strip();
			return RoutingException.noRoute("Für dieses Gebiet fehlen Routingdaten. Der Admin kann die Kachel "
				+ segment + " ergänzen.");
		}
		if (error.contains("position not mapped")) {
			return RoutingException.noRoute("Ein Wegpunkt liegt zu weit von einem befahrbaren Weg entfernt.");
		}
		return RoutingException.noRoute("Zwischen den Wegpunkten wurde kein Weg gefunden.");
	}
}
