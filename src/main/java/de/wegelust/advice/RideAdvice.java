package de.wegelust.advice;

import de.wegelust.advice.Advice.Part;
import de.wegelust.advice.Advice.Quiet;
import de.wegelust.advice.Advice.WeatherState;
import de.wegelust.advice.Hint.Kind;
import de.wegelust.departure.Arrivals;
import de.wegelust.departure.Daylight;
import de.wegelust.departure.Daylight.Light;
import de.wegelust.departure.RideDay;
import de.wegelust.departure.RideSection;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.holiday.Holidays;
import de.wegelust.poi.OpeningHours;
import de.wegelust.poi.OpeningHours.State;
import de.wegelust.poi.OpeningHours.Status;
import de.wegelust.poi.PoiType;
import de.wegelust.weather.RainLevel;
import de.wegelust.weather.RouteWeather;
import de.wegelust.weather.RouteWeather.SectionWeather;
import de.wegelust.weather.RouteWeather.Wind;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/** Collects what is important during a ride, and leaves out everything else. */
@Component
public class RideAdvice {

	/** More would not be read. */
	private static final int MAX_VISIBLE = 4;
	private static final int CLOSES_SOON_MINUTES = 15;
	/** When nobody may be at the reception any longer. */
	private static final LocalTime LATE = LocalTime.of(20, 0);
	private static final LocalTime MORNING = LocalTime.of(5, 0);
	/** In meters. Remembered places further away are not on the way. */
	private static final double MAX_DETOUR = 3_000;

	/** In km/h. */
	public static final double STRONG_GUSTS = 50;
	private static final double HIGH_UV = 6;
	private static final double LITTLE_WIND = 20;
	/** From then on a forecast is only a trend. */
	private static final int RELIABLE_DAYS = 3;
	/** Of the forecast, including today. */
	private static final int FORECAST_DAYS = 7;

	private final RouteWeather weather;
	private final Holidays holidays;

	RideAdvice(RouteWeather weather, Holidays holidays) {
		this.weather = weather;
		this.holidays = holidays;
	}

	/** @param weatherWanted whether the user allows to request it */
	public DepartureDays departureDays(ZonedDateTime now, boolean weatherWanted) {
		return new DepartureDays(now.toLocalDate(), weatherWanted && weather.isEnabled() ? RouteWeather.lastDay(now) : null);
	}

	/** @param weatherWanted whether the user allows to request it */
	public Advice of(List<Coordinate> line, Arrivals arrivals, List<Destination> destinations, ZonedDateTime now, boolean weatherWanted, boolean demo) {
		List<RideSection> sections = RideSection.of(line, arrivals);
		List<Light> light = sections.stream().map(section -> Daylight.at(section.place(), section.middle())).toList();
		List<Daylight.Change> sun = Daylight.changes(sections, arrivals);

		boolean wanted = weatherWanted && weather.isEnabled();
		RouteWeather.Result found = wanted ? weather.find(sections, now.toInstant(), demo)
			: new RouteWeather.Result(sections.stream().map(_ -> Optional.<SectionWeather>empty()).toList(), null);
		List<Part> course = new ArrayList<>();
		for (int i = 0; i < sections.size(); i++) {
			course.add(new Part(sections.get(i), light.get(i), found.sections().get(i).orElse(null)));
		}
		Instant end = RouteWeather.endOfForecast(now.toInstant());
		List<Part> tooEarly = wanted ? course.stream().filter(part -> !part.section().middle().toInstant().isBefore(end)).toList() : List.of();
		WeatherState state = !weather.isEnabled() ? WeatherState.DISABLED : !weatherWanted ? WeatherState.OFF : state(course, tooEarly.size());

		List<PlaceOnTime> places = places(line, arrivals, destinations);
		List<WindStretch> wind = WindStretch.of(course);
		List<Hint> hints = new ArrayList<>();
		for (RideDay day : arrivals.days()) {
			List<Part> parts = course.stream().filter(part -> part.section().day().equals(day)).toList();
			addWeather(hints, day, parts, wind, arrivals, now);
			addLight(hints, day, parts, sun, arrivals);
		}
		Set<String> lodgings = new HashSet<>();
		destinations.stream().filter(place -> place.type().category() == PoiType.Category.LODGING).forEach(place -> lodgings.add(place.id()));
		places.forEach(place -> hint(place, lodgings.contains(place.id()), arrivals).ifPresent(hints::add));

		return new Advice(order(hints), places, course, wind, sun, hints.isEmpty() && state == WeatherState.KNOWN && tooEarly.isEmpty() ? quiet(course) : null,
			state, tooEarly.isEmpty() ? null : tooEarly.getFirst().section().middle().toLocalDate().minusDays(FORECAST_DAYS - 1L), found.fetched());
	}

	private static WeatherState state(List<Part> course, int tooEarly) {
		long known = course.stream().filter(part -> part.weather() != null).count();
		if (tooEarly == course.size()) {
			return WeatherState.TOO_EARLY;
		}
		return known == 0 ? WeatherState.UNAVAILABLE : known + tooEarly < course.size() ? WeatherState.INCOMPLETE : WeatherState.KNOWN;
	}

	private static Quiet quiet(List<Part> course) {
		return new Quiet(course.stream().allMatch(part -> part.weather() != null && part.weather().rain() < RainLevel.LIGHT),
			course.stream().allMatch(part -> part.weather() != null && part.weather().wind() < LITTLE_WIND));
	}

	/** Of everything that is too much only the less dangerous is hidden, on whichever day it is. */
	private static List<Hint> order(List<Hint> hints) {
		Comparator<Hint> danger = Comparator.comparing(Hint::kind);
		Set<Hint> visible = new HashSet<>(hints.stream().sorted(danger.thenComparing(Hint::from)).limit(MAX_VISIBLE).toList());
		return hints.stream().sorted(Comparator.comparingInt(Hint::day).thenComparing(danger).thenComparing(Hint::from))
			.map(hint -> visible.contains(hint) ? hint.show() : hint).toList();
	}

	private static void addWeather(List<Hint> hints, RideDay day, List<Part> parts, List<WindStretch> wind, Arrivals arrivals, ZonedDateTime now) {
		boolean trend = arrivals.start(day).toLocalDate().isAfter(now.toLocalDate().plusDays(RELIABLE_DAYS));
		weatherHint(Kind.THUNDERSTORM, day, parts, SectionWeather::thunderstorm, SectionWeather::gusts, arrivals, trend).ifPresent(hints::add);
		weatherHint(Kind.GUSTS, day, parts, weather -> weather.gusts() >= STRONG_GUSTS, SectionWeather::gusts, arrivals, trend)
			.map(hint -> hint.withWind(windAt(wind, hint))).ifPresent(hints::add);
		weatherHint(Kind.RAIN, day, parts, weather -> weather.rain() >= RainLevel.JACKET, SectionWeather::rain, arrivals, trend).ifPresent(hints::add);
		weatherHint(Kind.UV, day, parts, weather -> weather.uv() >= HIGH_UV, SectionWeather::uv, arrivals, trend).ifPresent(hints::add);
	}

	/** One for the whole day, from the first to the last section. */
	private static Optional<Hint> weatherHint(Kind kind, RideDay day, List<Part> parts, Predicate<SectionWeather> matters,
											  ToDoubleFunction<SectionWeather> value, Arrivals arrivals, boolean trend) {
		List<Part> affected = parts.stream().filter(part -> part.weather() != null && matters.test(part.weather())).toList();
		if (affected.isEmpty()) {
			return Optional.empty();
		}
		Part strongest = affected.stream().max(Comparator.comparingDouble(part -> value.applyAsDouble(part.weather()))).orElseThrow();
		double from = affected.getFirst().section().fromMeters();
		double to = affected.getLast().section().toMeters();
		// what a thunderstorm brings has its own hints
		Double strength = kind == Kind.THUNDERSTORM ? null : value.applyAsDouble(strongest.weather());
		return Optional.of(new Hint(kind, day.number(), arrivals.at(day, from), arrivals.at(day, to), from, to,
			(strongest.section().fromMeters() + strongest.section().toMeters()) / 2, strength, null, null, trend, false));
	}

	/** That of the stretch around the strongest gusts, so that the hint tells the same as the map. */
	private static Wind windAt(List<WindStretch> wind, Hint hint) {
		return wind.stream().filter(stretch -> stretch.day() == hint.day() && stretch.fromMeters() <= hint.meters() && hint.meters() <= stretch.toMeters())
			.findFirst().orElseThrow().wind();
	}

	private static void addLight(List<Hint> hints, RideDay day, List<Part> parts, List<Daylight.Change> sun, Arrivals arrivals) {
		if (parts.isEmpty()) {
			return;
		}
		List<Daylight.Change> changes = sun.stream().filter(change -> change.day().equals(day)).toList();
		if (parts.getFirst().light() != Light.DAY) {
			hints.add(changes.isEmpty() ? light(Kind.LIGHT_ALWAYS, day, day.fromMeters(), day.toMeters(), arrivals)
				: light(Kind.LIGHT_MORNING, day, day.fromMeters(), changes.getFirst().meters(), arrivals));
		}
		if (parts.getLast().light() != Light.DAY && !changes.isEmpty()) {
			hints.add(light(Kind.LIGHT_EVENING, day, changes.getLast().meters(), day.toMeters(), arrivals));
		}
	}

	private static Hint light(Kind kind, RideDay day, double from, double to, Arrivals arrivals) {
		return new Hint(kind, day.number(), arrivals.at(day, from), arrivals.at(day, to), from, to, kind == Kind.LIGHT_MORNING ? to : from,
			null, null, null, false, false);
	}

	private List<PlaceOnTime> places(List<Coordinate> line, Arrivals arrivals, List<Destination> destinations) {
		double[] distances = Geo.cumulativeDistances(line);
		Holidays.Lookup lookup = holidays.lookup();
		List<PlaceOnTime> places = new ArrayList<>();
		Set<String> known = new HashSet<>();
		for (Destination destination : destinations) {
			double meters;
			if (destination.meters() != null) {
				meters = destination.meters();
			} else {
				// the route may lead to it as well
				Geo.Projection nearest = Geo.project(destination.position(), line, distances);
				if (known.contains(destination.id()) || nearest.distance() > MAX_DETOUR) {
					continue;
				}
				meters = nearest.along();
			}
			known.add(destination.id());
			ZonedDateTime arrival = arrivals.at(meters);
			Status status = OpeningHours.parse(destination.openingHours()).at(arrival.toLocalDateTime(),
				date -> lookup.at(date, destination.position()));
			places.add(new PlaceOnTime(destination.id(), destination.name(), arrival, meters, status.state(), destination.openingHours(),
				status.since(), status.until()));
		}
		return places;
	}

	private static Optional<Hint> hint(PlaceOnTime place, boolean lodging, Arrivals arrivals) {
		return kind(place, lodging).map(kind -> new Hint(kind, arrivals.dayAt(place.meters()).number(), place.arrival(), place.arrival(),
			place.meters(), place.meters(), place.meters(), null, null, place, false, false));
	}

	private static Optional<Kind> kind(PlaceOnTime place, boolean lodging) {
		LocalDateTime time = place.arrival().toLocalDateTime();
		boolean night = time.toLocalTime().isBefore(MORNING);
		if (place.state() == State.UNKNOWN) {
			// of others it is only shown at the place
			return lodging && (night || !time.toLocalTime().isBefore(LATE)) ? Optional.of(Kind.LATE_ARRIVAL) : Optional.empty();
		}
		if (place.state() == State.CLOSED) {
			return Optional.of(lodging && (night || place.since() != null) ? Kind.LATE_ARRIVAL : Kind.CLOSED);
		}
		return new Status(place.state(), place.since(), place.until()).closesWithin(time, CLOSES_SOON_MINUTES)
			? Optional.of(lodging ? Kind.LATE_ARRIVAL : Kind.CLOSED) : Optional.empty();
	}
}
