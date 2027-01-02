package de.wegelust.holiday;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.focus_shift.jollyday.core.CalendarHierarchy;
import de.focus_shift.jollyday.core.Holiday;
import de.focus_shift.jollyday.core.HolidayManager;
import de.focus_shift.jollyday.core.HolidayType;
import de.focus_shift.jollyday.core.ManagerParameters;
import de.wegelust.geo.Coordinate;
import de.wegelust.geocoding.AdministrativeRegion;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.geocoding.GeocodingException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Public holidays at a place, which depend on its country and often on its state, canton or department. There is no list of
 * countries here: the search for addresses tells in which one a place is, so new regions only need its data.
 */
@Component
public class Holidays {

	/** Regions with another name in OpenStreetMap. Of those that are not found only the holidays of the whole country are certain. */
	private static final Map<String, String> OTHER_NAMES = Map.of(
		"freiehansestadtbremen", "bremen", "unterelsass", "basrhin", "oberelsass", "hautrhin");

	/** More regions than anybody rides through. Photon is asked one after the other, and others need it as well. */
	private static final int MAX_SEARCHES = 30;

	/** Otherwise each place would wait again while nothing answers. */
	private static final Duration PAUSE = Duration.ofMinutes(1);

	private final Geocoder geocoder;
	private final Map<CountryYear, Calendar> calendars = new ConcurrentHashMap<>();
	private final Cache<Square, Optional<AdministrativeRegion>> regions = Caffeine.newBuilder()
		.maximumSize(5_000).expireAfterWrite(Duration.ofDays(1)).build();
	private volatile Instant pausedUntil = Instant.MIN;

	Holidays(Geocoder geocoder) {
		this.geocoder = geocoder;
	}

	/** For all places of one request, which may only search for a few regions that are not known yet. */
	public Lookup lookup() {
		AtomicInteger searches = new AtomicInteger(MAX_SEARCHES);
		return (date, place) -> at(date, place, searches);
	}

	private PublicHoliday at(LocalDate date, Coordinate place, AtomicInteger searches) {
		AdministrativeRegion region = region(place, searches).orElse(null);
		String country = region == null || region.countryCode() == null ? "" : region.countryCode().toUpperCase(Locale.ROOT);
		if (region == null || !HolidayManager.getSupportedCalendarCodes().contains(country)) {
			return PublicHoliday.POSSIBLE;
		}
		Calendar calendar = calendar(country, date);
		// cities that are a state of their own only have a name as city
		return Stream.of(region.state(), region.county(), region.state() == null ? region.city() : null)
			.map(name -> name == null ? null : calendar.regions().get(normalize(name)))
			.filter(Objects::nonNull).findFirst().orElse(calendar.country())
			.getOrDefault(date, PublicHoliday.NO);
	}

	private Optional<AdministrativeRegion> region(Coordinate place, AtomicInteger searches) {
		Square square = new Square(Math.round(place.lon() * 100), Math.round(place.lat() * 100));
		Optional<AdministrativeRegion> known = regions.getIfPresent(square);
		if (known != null) {
			return known;
		}
		if (Instant.now().isBefore(pausedUntil) || searches.getAndDecrement() <= 0) {
			return Optional.empty();
		}
		try {
			Optional<AdministrativeRegion> found = geocoder.findRegion(place);
			regions.put(square, found);
			return found;
		} catch (GeocodingException e) {
			pausedUntil = Instant.now().plus(PAUSE);
			return Optional.empty();
		}
	}

	private Calendar calendar(String country, LocalDate date) {
		return calendars.computeIfAbsent(new CountryYear(country, date.getYear()), Holidays::load);
	}

	private static Calendar load(CountryYear key) {
		HolidayManager manager = HolidayManager.getInstance(ManagerParameters.create(key.country().toLowerCase(Locale.ROOT)));
		Year year = Year.of(key.year());
		CalendarHierarchy country = manager.getCalendarHierarchy();
		Map<String, Map<LocalDate, PublicHoliday>> regions = new HashMap<>();
		country.getChildren().forEach((id, region) ->
			regions.put(normalize(region.getDescription(Locale.GERMAN)), days(manager, year, region, List.of(id))));
		return new Calendar(days(manager, year, country, List.of()), regions);
	}

	/** What is a holiday only in a part of the region is possible in all of it. */
	private static Map<LocalDate, PublicHoliday> days(HolidayManager manager, Year year, CalendarHierarchy region, List<String> ids) {
		Map<LocalDate, PublicHoliday> days = new HashMap<>();
		for (Holiday holiday : manager.getHolidays(year, ids.toArray(String[]::new))) {
			// some are only for banks or schools
			days.merge(holiday.getDate(), holiday.getType() == HolidayType.PUBLIC_HOLIDAY ? PublicHoliday.YES : PublicHoliday.POSSIBLE,
				(one, other) -> one.compareTo(other) > 0 ? one : other);
		}
		region.getChildren().forEach((id, part) -> {
			List<String> partIds = new ArrayList<>(ids);
			partIds.add(id);
			days(manager, year, part, partIds).keySet().forEach(date -> days.putIfAbsent(date, PublicHoliday.POSSIBLE));
		});
		return days;
	}

	private static String normalize(String name) {
		String letters = name.toLowerCase(Locale.GERMAN).replaceAll("\\P{L}", "");
		return OTHER_NAMES.getOrDefault(letters, letters);
	}

	private record CountryYear(String country, int year) {
	}

	/** @param regions by their normalized name */
	private record Calendar(Map<LocalDate, PublicHoliday> country, Map<String, Map<LocalDate, PublicHoliday>> regions) {
	}

	/** Tells whether a day is a holiday at a place. */
	public interface Lookup {

		PublicHoliday at(LocalDate date, Coordinate place);
	}

	/** About 1 km wide. */
	private record Square(long x, long y) {
	}
}
