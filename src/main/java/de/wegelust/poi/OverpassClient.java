package de.wegelust.poi;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.net.http.HttpClient;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Queries OpenStreetMap data with the Overpass API. Answers are cached to go easy on the public server. */
@Component
class OverpassClient implements PoiProvider {

	private static final Logger LOG = LoggerFactory.getLogger(OverpassClient.class);

	private static final String SERVER = "Der Overpass-Server, von dem die Daten kommen,";
	private static final String LATER = "Versuche es später noch einmal.";

	private static final Duration CACHE_DURATION = Duration.ofHours(24);
	private static final int CACHE_SIZE = 2000;

	private final RestClient client;
	private final JsonMapper mapper;

	private final Map<CacheKey, CacheEntry> cache = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<CacheKey, CacheEntry> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	OverpassClient(WegelustProperties properties, JsonMapper mapper) {
		HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(Duration.ofSeconds(60));
		this.client = RestClient.builder()
			.baseUrl(properties.overpass().url().toString())
			.defaultHeader("User-Agent", "bike-route-planner/1.0")
			.requestFactory(requestFactory)
			.build();
		this.mapper = mapper;
	}

	/** Requests whole tiles, so that a similar line or another distance can be answered from the cache. */
	@Override
	public List<Place> findNear(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters) {
		return findIn(Tile.near(line, maxDistanceMeters), categories);
	}

	@Override
	public void prepare(List<List<Coordinate>> lines, Set<PoiType.Category> categories, int maxDistanceMeters) {
		Set<Tile> tiles = new LinkedHashSet<>();
		lines.forEach(line -> tiles.addAll(Tile.near(line, maxDistanceMeters)));
		if (!tiles.isEmpty()) {
			findIn(tiles, categories);
		}
	}

	private List<Place> findIn(Set<Tile> tiles, Set<PoiType.Category> categories) {
		Map<CacheKey, List<Place>> known = new HashMap<>();
		Set<PoiType.Category> incomplete = EnumSet.noneOf(PoiType.Category.class);
		Set<Tile> missing = new LinkedHashSet<>();
		synchronized (cache) {
			for (PoiType.Category category : categories) {
				for (Tile tile : tiles) {
					CacheKey key = new CacheKey(tile, category);
					CacheEntry entry = cache.get(key);
					if (entry != null && entry.createdAt().plus(CACHE_DURATION).isAfter(Instant.now())) {
						known.put(key, entry.places());
					} else {
						incomplete.add(category);
						missing.add(tile);
					}
				}
			}
		}
		if (!missing.isEmpty()) {
			JsonNode elements = elements(request(query(missing, incomplete)));
			Map<CacheKey, List<Place>> loaded = new HashMap<>();
			for (PoiType.Category category : incomplete) {
				missing.forEach(tile -> loaded.put(new CacheKey(tile, category), new ArrayList<>()));
				for (Place place : parse(elements, category)) {
					// those outside belong to another tile
					loaded.getOrDefault(new CacheKey(Tile.of(place.position()), category), new ArrayList<>()).add(place);
				}
			}
			known.putAll(loaded);
			synchronized (cache) {
				loaded.forEach((key, places) -> cache.put(key, new CacheEntry(Instant.now(), List.copyOf(places))));
			}
		}
		// a fuel station with a hotel belongs to two categories
		Map<String, Place> places = new LinkedHashMap<>();
		for (PoiType.Category category : new TreeSet<>(categories)) {
			tiles.forEach(tile -> known.get(new CacheKey(tile, category)).forEach(place -> places.putIfAbsent(place.id(), place)));
		}
		return List.copyOf(places.values());
	}

	private static String query(Set<Tile> tiles, Set<PoiType.Category> categories) {
		List<String> filters = new ArrayList<>();
		if (categories.contains(PoiType.Category.SUPPLY)) {
			filters.addAll(List.of(
				"[\"shop\"~\"^(supermarket|convenience|bakery)$\"]",
				"[\"amenity\"~\"^(fuel|grave_yard)$\"]",
				"[\"landuse\"=\"cemetery\"]",
				"[\"tourism\"=\"alpine_hut\"]",
				"[\"amenity\"~\"^(restaurant|cafe|biergarten|pub|fast_food)$\"][\"name\"~\"" + PlaceTags.HUT_NAME + "\",i]",
				"[\"amenity\"=\"drinking_water\"]",
				"[\"drinking_water\"=\"yes\"]"));
		}
		if (categories.contains(PoiType.Category.LODGING)) {
			filters.add("[\"tourism\"~\"^(hotel|motel|guest_house|hostel|camp_site)$\"]");
		}
		return Tile.boxes(tiles).stream()
			.flatMap(box -> filters.stream().map(filter -> "nwr" + filter + box + ";"))
			.collect(Collectors.joining("", "[out:json][timeout:50];(", ");out bb;"));
	}

	private String request(String query) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("data", query);
		try {
			return client.post()
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form)
				.retrieve()
				.body(String.class);
		} catch (RestClientResponseException e) {
			LOG.warn("Overpass answered with status {}", e.getStatusCode());
			throw new PoiException(SERVER + " ist gerade ausgelastet.", LATER, e);
		} catch (RestClientException e) {
			LOG.warn("Overpass is not reachable: {}", String.valueOf(e.getMostSpecificCause()));
			// this is how the public server turns away those who ask too often
			if (e.contains(ConnectException.class) && !e.contains(UnresolvedAddressException.class)) {
				throw new PoiException(SERVER + " nimmt gerade keine Anfragen an, vermutlich waren es zu viele.", LATER, e);
			}
			throw new PoiException(SERVER + " ist nicht erreichbar.", "Besteht eine Internetverbindung?", e);
		}
	}

	private JsonNode elements(String body) {
		JsonNode root;
		try {
			root = mapper.readTree(body);
		} catch (JacksonException e) {
			throw new PoiException(SERVER + " hat unerwartet geantwortet.", LATER, e);
		}
		// a timeout is reported with status 200 and an incomplete result
		if (root.path("remark").asString("").contains("error")) {
			throw new PoiException("Die Suche hat zu lange gedauert.", LATER, null);
		}
		return root.path("elements");
	}

	private static List<Place> parse(JsonNode elements, PoiType.Category category) {
		List<Place> places = new ArrayList<>();
		for (JsonNode element : elements) {
			PlaceTags tags = new PlaceTags(element.path("tags").propertyStream()
				.collect(Collectors.toMap(Map.Entry::getKey, tag -> tag.getValue().asString(""))));
			PoiType type = tags.type(category);
			JsonNode bounds = element.path("bounds");
			Coordinate min = coordinate(bounds.isMissingNode() ? element : bounds, bounds.isMissingNode() ? "" : "min");
			Coordinate max = coordinate(bounds.isMissingNode() ? element : bounds, bounds.isMissingNode() ? "" : "max");
			if (type != null && min != null && max != null) {
				places.add(new Place(
					element.path("type").asString() + "/" + element.path("id").asString(),
					type,
					tags.name(),
					tags.openingHours(),
					tags.website(),
					new Coordinate((min.lon() + max.lon()) / 2, (min.lat() + max.lat()) / 2),
					Geo.distance(min, max) / 2));
			}
		}
		return places;
	}

	private static @Nullable Coordinate coordinate(JsonNode node, String prefix) {
		JsonNode lon = node.path(prefix + "lon");
		JsonNode lat = node.path(prefix + "lat");
		return lon.isNumber() && lat.isNumber() ? new Coordinate(lon.asDouble(), lat.asDouble()) : null;
	}

	private record CacheKey(Tile tile, PoiType.Category category) {
	}

	private record CacheEntry(Instant createdAt, List<Place> places) {
	}
}
