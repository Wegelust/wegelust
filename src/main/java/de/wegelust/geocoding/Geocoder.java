package de.wegelust.geocoding;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geocoding.PhotonClient.Hit;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Finds places by their name or address, also while that is still being typed. */
@Service
public class Geocoder {

	static final int MAX_PLACES = 7;
	/** More than are shown, because several of them can be the same place. */
	private static final int HITS = 20;

	/** Photon only finds what is near, or only what is well-known, so it is asked for both. */
	private static final double NEARBY = 0.4;
	private static final double WELL_KNOWN = 0.7;

	/** A station consists of a point and a building, for example. */
	private static final double SAME_PLACE_METERS = 400;

	private static final double HOUSE_KILOMETERS = 0.1;
	private static final double STREET_KILOMETERS = 0.3;
	/** Camp sites can be far away from the next street. */
	private static final double REGION_KILOMETERS = 5;

	/** Nobody rides to the middle of a whole state. */
	private static final Set<String> TOO_LARGE = Set.of("county", "state", "country");

	/** New data is imported once a month. */
	private static final Duration OUTDATED = Duration.ofDays(61);

	private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
	private static final Map<String, String> ABBREVIATIONS = Map.of("hbf", "Hauptbahnhof", "hb", "Hauptbahnhof", "bhf", "Bahnhof");

	private final PhotonClient photon;
	/** Many pages need it, and they must not wait for Photon again and again while it does not answer. */
	private final Cache<String, Optional<Instant>> dataFrom = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(5)).build();

	Geocoder(PhotonClient photon) {
		this.photon = photon;
	}

	/**
	 * The best ones first.
	 *
	 * @throws GeocodingException if that is not possible at the moment
	 */
	public List<FoundPlace> search(String text, Focus focus) {
		Optional<FoundPlace> position = Coordinates.parse(text);
		if (position.isPresent()) {
			return List.of(position.get());
		}
		String query = expand(text);
		Set<String> words = words(query);
		if (words.isEmpty()) {
			return List.of();
		}
		List<Hit> hits = merge(photon.search(query, focus, NEARBY, HITS), photon.search(query, focus, WELL_KNOWN, HITS));
		// stable, otherwise they stay in the order of Photon
		hits.sort(Comparator.comparingInt(hit -> rank(hit, words)));
		List<FoundPlace> places = new ArrayList<>();
		for (Hit hit : hits) {
			FoundPlace place = toPlace(hit, words);
			if (place != null && places.stream().noneMatch(other -> isSame(place, other))) {
				places.add(place);
			}
			if (places.size() == MAX_PLACES) {
				break;
			}
		}
		return places;
	}

	/**
	 * The address at this position. The nearest house tells the street, because long streets are only known by a point in their
	 * middle, which can be farther away than that of the next street.
	 *
	 * @throws GeocodingException if that is not possible at the moment
	 */
	public Optional<Address> findAddress(Coordinate position) {
		for (Hit house : photon.findNear(position.lon(), position.lat(), "house", HOUSE_KILOMETERS, 10)) {
			if (house.street() != null && house.houseNumber() != null) {
				FoundPlace address = toPlace(house.withoutName(), Set.of());
				FoundPlace street = toPlace(house.toStreet(), Set.of());
				if (address != null && street != null) {
					return Optional.of(new Address(address.label(), street));
				}
			}
		}
		return photon.findNear(position.lon(), position.lat(), "street", STREET_KILOMETERS, 1).stream()
			.map(hit -> toPlace(hit, Set.of())).filter(Objects::nonNull).findFirst()
			.map(street -> new Address(street.label(), street));
	}

	/**
	 * The state and the country of this position, empty if there is no street around.
	 *
	 * @throws GeocodingException if that is not possible at the moment
	 */
	public Optional<AdministrativeRegion> findRegion(Coordinate position) {
		return photon.findNear(position.lon(), position.lat(), "street", REGION_KILOMETERS, 1).stream().findFirst()
			.map(hit -> new AdministrativeRegion(hit.countryCode(), hit.state(), hit.county(), hit.city()));
	}

	/** When the data was taken from OpenStreetMap, empty if that is not known. */
	public Optional<Instant> dataFrom() {
		return dataFrom.get("", _ -> photon.dataFrom());
	}

	/** Whether somebody has to import new data. */
	public boolean isOutdated() {
		return dataFrom().filter(time -> time.isBefore(Instant.now().minus(OUTDATED))).isPresent();
	}

	/**
	 * First what contains all words completely, for example Berlin before the Berliner Platz around the corner. Among them
	 * cities are the most likely ones, such as Freiburg im Breisgau before the smaller Freiburg in Switzerland.
	 */
	private static int rank(Hit hit, Set<String> words) {
		if (!words(hit).containsAll(words)) {
			return 2;
		}
		return "place".equals(hit.key()) && "city".equals(hit.value()) && words(hit.name()).containsAll(words) ? 0 : 1;
	}

	/** Alternately one of each. */
	private static List<Hit> merge(List<Hit> nearby, List<Hit> wellKnown) {
		List<Hit> merged = new ArrayList<>();
		for (int i = 0; i < Math.max(nearby.size(), wellKnown.size()); i++) {
			if (i < nearby.size()) {
				merged.add(nearby.get(i));
			}
			if (i < wellKnown.size()) {
				merged.add(wellKnown.get(i));
			}
		}
		return merged;
	}

	/** Photon only knows the words as they are written on the map. */
	private static String expand(String text) {
		return Arrays.stream(text.strip().split("\\s+"))
			.map(word -> ABBREVIATIONS.getOrDefault(word.toLowerCase(Locale.ROOT).replaceAll("[.,]+$", ""), word))
			.collect(Collectors.joining(" "));
	}

	private static Set<String> words(@Nullable String text) {
		return text == null ? Set.of() : SEPARATORS.splitAsStream(text.toLowerCase(Locale.GERMAN))
			.filter(word -> !word.isEmpty()).collect(Collectors.toSet());
	}

	private static Set<String> words(Hit hit) {
		Set<String> words = new HashSet<>();
		Stream.of(hit.name(), hit.street(), hit.houseNumber(), hit.postcode(), hit.district(), hit.city(), hit.country())
			.forEach(text -> words.addAll(words(text)));
		return words;
	}

	private static @Nullable FoundPlace toPlace(Hit hit, Set<String> searched) {
		boolean address = isAddress(hit, searched);
		String name = address ? address(hit) : hit.name();
		if (name == null || TOO_LARGE.contains(hit.layer() == null ? "" : hit.layer())) {
			return null;
		}
		String town = hit.city() == null || hit.city().equals(name) ? null : hit.city();
		// where it is within the town, for a town where that is
		String within = address ? null : hit.street() != null ? hit.street() : town != null ? hit.district() : hit.county();
		String postcode = address && town != null && hit.postcode() != null ? hit.postcode() + " " : "";
		String country = "DE".equals(hit.countryCode()) || Objects.equals(name, hit.country()) ? null : hit.country();
		String details = Stream.of(within, town == null ? null : postcode + town, country)
			.filter(part -> part != null && !part.equals(name)).distinct().collect(Collectors.joining(", "));
		String label = town == null || words(name).containsAll(words(town)) ? name : name + ", " + town;
		return new FoundPlace(name, details, address ? "Adresse" : PlaceKind.of(hit), label, hit.lon(), hit.lat());
	}

	/** A house often is only known by the shops and offices in it. Whoever searches its number does not mean any of them. */
	private static boolean isAddress(Hit hit, Set<String> searched) {
		if (hit.street() == null || hit.houseNumber() == null) {
			return false;
		}
		return hit.name() == null || (searched.containsAll(words(hit.houseNumber()))
			&& words(hit.name()).stream().noneMatch(searched::contains));
	}

	private static @Nullable String address(Hit hit) {
		return "FR".equals(hit.countryCode()) ? hit.houseNumber() + " " + hit.street() : hit.street() + " " + hit.houseNumber();
	}

	/** A long street consists of many parts, which are all in the same town. */
	private static boolean isSame(FoundPlace a, FoundPlace b) {
		if (!words(a.name()).equals(words(b.name()))) {
			return false;
		}
		return a.label().equals(b.label()) && ("Straße".equals(a.kind()) || "Adresse".equals(a.kind())) && Objects.equals(a.kind(), b.kind())
			|| Geo.distance(new Coordinate(a.lon(), a.lat()), new Coordinate(b.lon(), b.lat())) < SAME_PLACE_METERS;
	}
}
