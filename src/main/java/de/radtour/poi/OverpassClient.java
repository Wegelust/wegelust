package de.radtour.poi;

import de.radtour.RadtourProperties;
import de.radtour.geo.Coordinate;
import org.jspecify.annotations.Nullable;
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

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Queries OpenStreetMap data with the Overpass API. Answers are cached to go easy on the public server. */
@Component
class OverpassClient implements PoiProvider {

	private static final Duration CACHE_DURATION = Duration.ofHours(24);
	private static final int CACHE_SIZE = 50;

	/** Many huts where food is served are only tagged as restaurants, their names tell what they are. In lower case. */
	private static final String HUT_NAME = "(^|[^p])alm([ -]|$)|(alp|hütte)([ -]|$)|jausenstation|berghaus|berggast"
		+ "|bergrestaurant|alpengast|alpwirtschaft|alprestaurant";
	private static final Pattern HUT_NAME_PATTERN = Pattern.compile(HUT_NAME, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	private static final Set<String> GASTRONOMY = Set.of("restaurant", "cafe", "biergarten", "pub", "fast_food");

	private final RestClient client;
	private final JsonMapper mapper;

	private final Map<String, CacheEntry> cache = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	OverpassClient(RadtourProperties properties, JsonMapper mapper) {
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

	@Override
	public List<Place> findNear(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters) {
		String query = query(line, categories, maxDistanceMeters);
		synchronized (cache) {
			CacheEntry entry = cache.get(query);
			if (entry != null && entry.createdAt().plus(CACHE_DURATION).isAfter(Instant.now())) {
				return entry.places();
			}
		}
		List<Place> places = parse(request(query), categories);
		synchronized (cache) {
			cache.put(query, new CacheEntry(Instant.now(), places));
		}
		return places;
	}

	static String query(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters) {
		String around = line.stream()
			.map(point -> String.format(Locale.ROOT, "%.5f,%.5f", point.lat(), point.lon()))
			.collect(Collectors.joining(",", "(around:" + maxDistanceMeters + ",", ")"));
		StringBuilder query = new StringBuilder("[out:json][timeout:50];(");
		if (categories.contains(PoiType.Category.SUPPLY)) {
			query.append("nwr[\"shop\"~\"^(supermarket|bakery)$\"]").append(around).append(";")
				.append("nwr[\"amenity\"~\"^(fuel|grave_yard)$\"]").append(around).append(";")
				.append("nwr[\"landuse\"=\"cemetery\"]").append(around).append(";")
				.append("nwr[\"tourism\"=\"alpine_hut\"]").append(around).append(";")
				.append("nwr[\"amenity\"~\"^(restaurant|cafe|biergarten|pub|fast_food)$\"][\"name\"~\"").append(HUT_NAME)
				.append("\",i]").append(around).append(";")
				.append("nwr[\"amenity\"=\"drinking_water\"]").append(around).append(";")
				.append("nwr[\"drinking_water\"=\"yes\"]").append(around).append(";");
		}
		if (categories.contains(PoiType.Category.LODGING)) {
			query.append("nwr[\"tourism\"~\"^(hotel|motel|guest_house|hostel|camp_site)$\"]").append(around).append(";");
		}
		return query.append(");out center tags;").toString();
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
			throw new PoiException("Der Overpass-Server ist gerade ausgelastet. Bitte in einer Minute erneut suchen.", e);
		} catch (RestClientException e) {
			throw new PoiException("Der Overpass-Server ist nicht erreichbar. Besteht eine Internetverbindung?", e);
		}
	}

	private List<Place> parse(String body, Set<PoiType.Category> categories) {
		JsonNode root;
		try {
			root = mapper.readTree(body);
		} catch (JacksonException e) {
			throw new PoiException("Der Overpass-Server hat unerwartet geantwortet. Bitte später erneut suchen.", e);
		}
		// a timeout is reported with status 200 and an incomplete result
		if (root.path("remark").asString("").contains("error")) {
			throw new PoiException("Die Suche hat zu lange gedauert. Mit kleinerem Abstand erneut suchen.", null);
		}
		List<Place> places = new ArrayList<>();
		for (JsonNode element : root.path("elements")) {
			JsonNode tags = element.path("tags");
			JsonNode position = element.has("center") ? element.path("center") : element;
			PoiType type = type(tags, categories);
			if (type != null && position.has("lat") && position.has("lon")) {
				places.add(new Place(
					element.path("type").asString() + "/" + element.path("id").asString(),
					type,
					tags.path("name").asString(null),
					tags.path("opening_hours").asString(null),
					website(tags),
					new Coordinate(position.get("lon").asDouble(), position.get("lat").asDouble()),
					element.has("center")));
			}
		}
		return List.copyOf(places);
	}

	/** Anyone can edit the tags, so only addresses of websites are accepted. The scheme is often missing. */
	private static @Nullable String website(JsonNode tags) {
		String website = first(tags, "website", "contact:website", "url");
		if (website == null) {
			return null;
		}
		String address = website.matches("(?i)[a-z0-9-]+(\\.[a-z0-9-]+)+([/?#].*)?") ? "https://" + website : website;
		return address.matches("(?i)https?://\\S+") ? address : null;
	}

	/** The first value of the first of these tags that is present. Several values are separated by semicolons. */
	private static @Nullable String first(JsonNode tags, String... keys) {
		return Arrays.stream(keys)
			.map(key -> tags.path(key).asString("").split(";", 2)[0].strip())
			.filter(value -> !value.isEmpty())
			.findFirst()
			.orElse(null);
	}

	/** A place can belong to several categories, for example a fuel station with a hotel. Only the searched ones count. */
	private static @Nullable PoiType type(JsonNode tags, Set<PoiType.Category> categories) {
		PoiType supply = categories.contains(PoiType.Category.SUPPLY) ? supplyType(tags) : null;
		return supply == null && categories.contains(PoiType.Category.LODGING) ? lodgingType(tags) : supply;
	}

	private static @Nullable PoiType supplyType(JsonNode tags) {
		return switch (tags.path("shop").asString("")) {
			case "supermarket" -> PoiType.SUPERMARKET;
			case "bakery" -> PoiType.BAKERY;
			default -> {
				if (tags.path("amenity").asString("").equals("fuel")) {
					yield PoiType.FUEL;
				}
				if (isHut(tags)) {
					yield PoiType.HUT;
				}
				if (isDrinkingWater(tags)) {
					yield PoiType.DRINKING_WATER;
				}
				yield tags.path("amenity").asString("").equals("grave_yard")
					|| tags.path("landuse").asString("").equals("cemetery") ? PoiType.CEMETERY : null;
			}
		};
	}

	/** Huts without a host are tagged as "wilderness_hut", there is nothing to eat. */
	private static boolean isHut(JsonNode tags) {
		if (Set.of("no", "private").contains(tags.path("access").asString(""))) {
			return false;
		}
		return tags.path("tourism").asString("").equals("alpine_hut")
			|| (GASTRONOMY.contains(tags.path("amenity").asString(""))
			&& HUT_NAME_PATTERN.matcher(tags.path("name").asString("")).find());
	}

	/** Fountains only count if their water is known to be drinkable. Campsites and the like also have water, but not for everyone. */
	private static boolean isDrinkingWater(JsonNode tags) {
		String drinkable = tags.path("drinking_water").asString("");
		if (drinkable.equals("no") || Set.of("no", "private", "customers").contains(tags.path("access").asString(""))) {
			return false;
		}
		String amenity = tags.path("amenity").asString("");
		return amenity.equals("drinking_water") || (drinkable.equals("yes")
			&& (Set.of("fountain", "water_point", "watering_place").contains(amenity)
			|| tags.path("natural").asString("").equals("spring")
			|| Set.of("water_tap", "water_well").contains(tags.path("man_made").asString(""))));
	}

	private static @Nullable PoiType lodgingType(JsonNode tags) {
		return switch (tags.path("tourism").asString("")) {
			case "hotel", "motel" -> PoiType.HOTEL;
			case "guest_house" -> PoiType.GUEST_HOUSE;
			case "hostel" -> PoiType.HOSTEL;
			case "camp_site" -> PoiType.CAMP_SITE;
			default -> null;
		};
	}

	private record CacheEntry(Instant createdAt, List<Place> places) {
	}
}
