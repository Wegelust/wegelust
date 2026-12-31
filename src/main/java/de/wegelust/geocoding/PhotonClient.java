package de.wegelust.geocoding;

import de.wegelust.WegelustProperties;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Photon knows addresses and places from OpenStreetMap. It runs next to Wegelust, so no search leaves the server. */
@Component
class PhotonClient {

	private static final Logger LOG = LoggerFactory.getLogger(PhotonClient.class);

	/** Many of them have the name of something that is more likely to be meant, such as a station. */
	private static final List<String> EXCLUDED = List.of("information", "boundary:political", "railway:platform", "railway:stop",
		"railway:tram_stop", "railway:subway_entrance", "railway:signal_box", "railway:site", "highway:bus_stop",
		"highway:platform", "highway:traffic_sign", "highway:construction", "highway:motorway_junction", "highway:motorway",
		"highway:motorway_link", "amenity:bicycle_rental", "amenity:car_sharing", "amenity:parking", "amenity:bicycle_parking",
		"amenity:charging_station");

	/** Answers are read as bytes, because the encoding of a text would depend on the header. */
	private static final byte[] NOTHING = {'{', '}'};

	private final RestClient client;
	private final JsonMapper mapper;

	PhotonClient(WegelustProperties properties, JsonMapper mapper) {
		HttpClient httpClient = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(2))
			.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(Duration.ofSeconds(5));
		this.client = RestClient.builder()
			.baseUrl(properties.geocoding().url().toString())
			.requestFactory(requestFactory)
			.build();
		this.mapper = mapper;
	}

	/**
	 * @param prominence how much it matters that a place is well-known, compared with how near it is. From 0 to 1.
	 * @throws GeocodingException if Photon does not answer
	 */
	List<Hit> search(String text, Focus focus, double prominence, int limit) {
		return find(uri -> uri.path("/api")
			.queryParam("q", "{text}")
			.queryParam("lon", focus.lon()).queryParam("lat", focus.lat()).queryParam("zoom", focus.photonZoom())
			.queryParam("location_bias_scale", prominence)
			.queryParam("lang", "de").queryParam("limit", limit)
			.queryParam("osm_tag", EXCLUDED.stream().map(tag -> "!" + tag).toArray())
			.build(text));
	}

	/**
	 * What is around the corner, the nearest one first.
	 *
	 * @param layer house or street
	 * @throws GeocodingException if Photon does not answer
	 */
	List<Hit> findNear(double lon, double lat, String layer, double kilometers, int limit) {
		return find(uri -> uri.path("/reverse")
			.queryParam("lon", lon).queryParam("lat", lat).queryParam("radius", kilometers)
			.queryParam("layer", layer).queryParam("lang", "de").queryParam("limit", limit)
			.build());
	}

	private List<Hit> find(Function<UriBuilder, URI> uri) {
		try {
			byte[] body = client.get().uri(uri).retrieve().body(byte[].class);
			return hits(mapper.readTree(body == null ? NOTHING : body));
		} catch (RestClientException | JacksonException e) {
			// without its message, which contains what somebody has searched
			LOG.warn("Photon does not answer: {}", e.getClass().getSimpleName());
			throw new GeocodingException(e);
		}
	}

	/** When the data was taken from OpenStreetMap, empty if Photon does not answer. */
	Optional<Instant> dataFrom() {
		try {
			byte[] body = client.get().uri("/status").retrieve().body(byte[].class);
			return Optional.of(Instant.parse(mapper.readTree(body == null ? NOTHING : body).path("import_date").asString("")));
		} catch (RestClientException | JacksonException | DateTimeException e) {
			LOG.info("Photon does not tell how old its data is: {}", e.getClass().getSimpleName());
			return Optional.empty();
		}
	}

	private static List<Hit> hits(JsonNode answer) {
		List<Hit> hits = new ArrayList<>();
		for (JsonNode feature : answer.path("features")) {
			JsonNode position = feature.path("geometry").path("coordinates");
			JsonNode values = feature.path("properties");
			hits.add(new Hit(position.path(0).asDouble(), position.path(1).asDouble(),
				text(values, "osm_key"), text(values, "osm_value"), text(values, "type"),
				text(values, "name"), text(values, "street"), text(values, "housenumber"), text(values, "postcode"),
				text(values, "district"), text(values, "city"), text(values, "county"), text(values, "state"),
				text(values, "country"), text(values, "countrycode")));
		}
		return hits;
	}

	private static @Nullable String text(JsonNode values, String name) {
		String text = values.path(name).asString("").strip();
		return text.isEmpty() ? null : text;
	}

	/**
	 * @param key   and value are the tag in OpenStreetMap, for example railway and station
	 * @param layer what Photon calls type, for example house, street or city
	 */
	record Hit(double lon, double lat, @Nullable String key, @Nullable String value, @Nullable String layer,
			   @Nullable String name, @Nullable String street, @Nullable String houseNumber, @Nullable String postcode,
			   @Nullable String district, @Nullable String city, @Nullable String county, @Nullable String state,
			   @Nullable String country, @Nullable String countryCode) {

		/** Only its address, without the name of the shop in it. */
		Hit withoutName() {
			return new Hit(lon, lat, key, value, layer, null, street, houseNumber, postcode, district, city, county, state, country, countryCode);
		}

		/** The street in which it is. */
		Hit toStreet() {
			return new Hit(lon, lat, null, null, "street", street, null, null, postcode, district, city, county, state, country, countryCode);
		}
	}
}
