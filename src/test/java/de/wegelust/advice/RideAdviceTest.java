package de.wegelust.advice;

import de.wegelust.advice.Advice.Quiet;
import de.wegelust.advice.Advice.WeatherState;
import de.wegelust.advice.Hint.Kind;
import de.wegelust.departure.Arrivals;
import de.wegelust.departure.RideDay;
import de.wegelust.departure.RideSection;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.holiday.Holidays;
import de.wegelust.holiday.PublicHoliday;
import de.wegelust.poi.OpeningHours.State;
import de.wegelust.poi.PoiType;
import de.wegelust.weather.RouteWeather;
import de.wegelust.weather.RouteWeather.SectionWeather;
import de.wegelust.weather.RouteWeather.Wind;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RideAdviceTest {

	private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
	private static final ZonedDateTime NOW = LocalDateTime.parse("2027-06-14T08:00").atZone(BERLIN);
	private static final SectionWeather FINE = weather(0, 10, 20, 3, false);
	/** From west to east, about 72 km. */
	private static final List<Coordinate> LINE = List.of(new Coordinate(8, 49, null), new Coordinate(9, 49, null));
	private static final double LENGTH = Geo.length(LINE);

	private final RouteWeather weather = mock(RouteWeather.class);
	private final Holidays holidays = mock(Holidays.class);
	private final RideAdvice advice = new RideAdvice(weather, holidays);

	@BeforeEach
	void fineWeather() {
		when(weather.isEnabled()).thenReturn(true);
		when(holidays.lookup()).thenReturn((_, _) -> PublicHoliday.NO);
		everywhere(_ -> FINE);
	}

	@Test
	void tellsNothingWhenEverythingIsFine() {
		Advice result = advise("2027-06-14T10:00");

		assertThat(result.hints()).isEmpty();
		assertThat(result.quiet()).isEqualTo(new Quiet(true, true));
		assertThat(result.weather()).isEqualTo(WeatherState.KNOWN);
	}

	@Test
	void warnsOfRainFromItsBeginningToItsEnd() {
		everywhere(section -> section.fromMeters() > 20_000 && section.toMeters() < 30_500 ? weather(section.fromMeters() > 25_000 ? 4 : 1, 10, 20, 3, false) : FINE);

		assertThat(advise("2027-06-14T10:00").hints()).singleElement().satisfies(hint -> {
			assertThat(hint.kind()).isEqualTo(Kind.RAIN);
			assertThat(hint.value()).isEqualTo(4);
			assertThat(hint.fromMeters()).isBetween(20_000.0, 21_100.0);
			assertThat(hint.toMeters()).isBetween(29_400.0, 30_500.0);
			assertThat(hint.from().toLocalTime()).isBetween(LocalTime.of(11, 0), LocalTime.of(11, 4));
			assertThat(hint.visible()).isTrue();
			assertThat(hint.trend()).isFalse();
		});
	}

	@Test
	void lightRainIsNoHintButNotDryEither() {
		everywhere(_ -> weather(0.9, 25, 40, 5, false));

		Advice result = advise("2027-06-14T10:00");
		assertThat(result.hints()).isEmpty();
		assertThat(result.quiet()).isEqualTo(new Quiet(false, false));
	}

	@Test
	void showsTheFourMostDangerousHints() {
		everywhere(_ -> weather(5, 30, 60, 7, true));

		// closed on Mondays
		Advice result = advise("2027-06-14T20:30", place("bakery", PoiType.BAKERY, "Tu-Su 08:00-18:00", 30_000.0),
			place("hotel", PoiType.HOTEL, null, LENGTH));

		assertThat(result.hints()).extracting(Hint::kind, Hint::visible).containsExactly(tuple(Kind.THUNDERSTORM, true), tuple(Kind.GUSTS, true),
			tuple(Kind.LIGHT_EVENING, true), tuple(Kind.RAIN, true), tuple(Kind.LATE_ARRIVAL, false), tuple(Kind.CLOSED, false), tuple(Kind.UV, false));
		assertThat(result.hints().get(1).wind()).isEqualTo(Wind.TAIL);
	}

	@Test
	void gustsComeFromWhereTheyMostlyComeFromThere() {
		everywhere(section -> section.fromMeters() > 30_000 && section.toMeters() < 32_500
			? new SectionWeather(0, 50, false, 20, 270, 70, 3, Wind.LEFT, Wind.LEFT) : weather(0, 20, 60, 3, false));

		assertThat(advise("2027-06-14T10:00").hints()).singleElement().satisfies(hint -> {
			assertThat(hint.value()).isEqualTo(70);
			assertThat(hint.wind()).isEqualTo(Wind.TAIL);
		});
	}

	@Test
	void warnsOfPlacesThatAreClosedOrCloseSoon() {
		// 20 km/h, so after 20 km it is 11 o'clock
		Advice result = advise("2027-06-14T10:00", place("open", PoiType.BAKERY, "Mo-Sa 07:00-18:00", 20_000.0),
			place("soon", PoiType.CAFE, "Mo-Sa 07:00-11:15", 20_000.0), place("closed", PoiType.BAKERY, "Mo-Sa 07:00-10:30", 20_000.0),
			place("unknown", PoiType.BAKERY, null, 20_000.0));

		assertThat(result.hints()).extracting(Hint::kind, hint -> hint.place().id()).containsExactlyInAnyOrder(tuple(Kind.CLOSED, "soon"), tuple(Kind.CLOSED, "closed"));
		assertThat(result.places()).extracting(PlaceOnTime::id, PlaceOnTime::state).containsExactly(tuple("open", State.OPEN), tuple("soon", State.OPEN),
			tuple("closed", State.CLOSED), tuple("unknown", State.UNKNOWN));
	}

	@Test
	void lodgingsWithoutHoursAreOnlyAProblemInTheEvening() {
		assertThat(advise("2027-06-14T10:00", place("hotel", PoiType.HOTEL, null, LENGTH)).hints()).isEmpty();
		assertThat(advise("2027-06-14T16:45", place("hotel", PoiType.HOTEL, null, LENGTH)).hints()).extracting(Hint::kind).containsExactly(Kind.LATE_ARRIVAL);
	}

	@Test
	void tellsWhenTheReceptionIsClosed() {
		assertThat(advise("2027-06-14T14:00", place("hotel", PoiType.HOTEL, "Mo-Su 07:00-17:00", LENGTH)).hints()).extracting(Hint::kind)
			.containsExactly(Kind.LATE_ARRIVAL);
		// it has not opened this season
		assertThat(advise("2027-06-14T14:00", place("camp", PoiType.CAMP_SITE, "Jul-Oct", LENGTH)).hints()).extracting(Hint::kind)
			.containsExactly(Kind.CLOSED);
	}

	@Test
	void rememberedPlacesAreReachedWhereTheRouteIsNearest() {
		Destination near = new Destination("near", PoiType.BAKERY, "Bäcker", "Mo-Sa 07:00-18:00", new Coordinate(8.5, 49.01, null), null);
		Destination far = new Destination("far", PoiType.BAKERY, "Bäcker", "Mo-Sa 07:00-18:00", new Coordinate(8.5, 49.1, null), null);

		assertThat(advise("2027-06-14T10:00", near, far).places()).singleElement().satisfies(place -> {
			assertThat(place.id()).isEqualTo("near");
			assertThat(place.meters()).isCloseTo(LENGTH / 2, within(200.0));
		});
	}

	@Test
	void warnsOfPlacesThatAreClosedOnAHoliday() {
		when(holidays.lookup()).thenReturn((date, place) ->
			date.equals(LocalDate.parse("2027-06-14")) && place.equals(LINE.getFirst()) ? PublicHoliday.YES : PublicHoliday.NO);

		assertThat(advise("2027-06-14T10:00", place("bakery", PoiType.BAKERY, "Mo-Sa 07:00-18:00; PH off", 20_000.0)).hints())
			.extracting(Hint::kind).containsExactly(Kind.CLOSED);
		assertThat(advise("2027-06-15T10:00", place("bakery", PoiType.BAKERY, "Mo-Sa 07:00-18:00; PH off", 20_000.0)).hints()).isEmpty();
	}

	@Test
	void lightIsNecessaryBeforeSunriseAndAfterSunset() {
		Advice morning = advise("2027-06-15T04:00");
		assertThat(morning.hints()).singleElement().satisfies(hint -> {
			assertThat(hint.kind()).isEqualTo(Kind.LIGHT_MORNING);
			assertThat(hint.fromMeters()).isZero();
			assertThat(hint.to().getHour()).isEqualTo(5);
		});
		Advice evening = advise("2027-06-14T20:00");
		assertThat(evening.hints()).singleElement().satisfies(hint -> {
			assertThat(hint.kind()).isEqualTo(Kind.LIGHT_EVENING);
			assertThat(hint.from().getHour()).isEqualTo(21);
			assertThat(hint.toMeters()).isCloseTo(LENGTH, within(1.0));
		});
		Advice night = advise("2027-06-14T22:30");
		assertThat(night.hints()).singleElement().satisfies(hint -> {
			assertThat(hint.kind()).isEqualTo(Kind.LIGHT_ALWAYS);
			assertThat(hint.fromMeters()).isZero();
			assertThat(hint.toMeters()).isCloseTo(LENGTH, within(1.0));
		});
	}

	@Test
	void hintsOfTripsAreSortedByDay() {
		everywhere(section -> section.day().number() == 1 ? weather(2, 10, 20, 3, false) : weather(0, 10, 60, 3, false));
		List<RideDay> days = List.of(new RideDay(1, 0, 30_000), new RideDay(6, 30_000, LENGTH));

		Advice result = advice.of(LINE, Arrivals.of(LocalDateTime.parse("2027-06-14T10:00"), BERLIN, 20, LENGTH, days), List.of(), NOW, true, false);

		assertThat(result.hints()).extracting(Hint::kind, Hint::day, Hint::trend).containsExactly(tuple(Kind.RAIN, 1, false), tuple(Kind.GUSTS, 6, true));
	}

	@Test
	void tellsWhenThereWillBeAForecast() {
		when(weather.find(anyList(), any(), anyBoolean())).thenAnswer(call -> result(call.getArgument(0), _ -> null));

		Advice result = advise("2027-06-30T10:00");

		assertThat(result.weather()).isEqualTo(WeatherState.TOO_EARLY);
		assertThat(result.availableFrom()).isEqualTo(LocalDate.parse("2027-06-24"));
		assertThat(result.quiet()).isNull();
	}

	@Test
	void everythingElseWorksWithoutWeather() {
		everywhere(_ -> null);

		Advice result = advise("2027-06-14T20:00");

		assertThat(result.weather()).isEqualTo(WeatherState.UNAVAILABLE);
		assertThat(result.hints()).extracting(Hint::kind).containsExactly(Kind.LIGHT_EVENING);
	}

	@Test
	void anIncompleteForecastIsNeverQuiet() {
		everywhere(section -> section.fromMeters() < 30_000 ? FINE : null);

		Advice result = advise("2027-06-14T10:00");

		assertThat(result.weather()).isEqualTo(WeatherState.INCOMPLETE);
		assertThat(result.quiet()).isNull();
	}

	@Test
	void nothingIsRequestedForThoseWhoDoNotWantIt() {
		Advice result = advice.of(LINE, arrivals("2027-06-14T10:00"), List.of(), NOW, false, false);

		assertThat(result.weather()).isEqualTo(WeatherState.OFF);
		verify(weather, never()).find(anyList(), any(), anyBoolean());
	}

	private Advice advise(String departure, Destination... destinations) {
		return advice.of(LINE, arrivals(departure), List.of(destinations), NOW, true, false);
	}

	private static Arrivals arrivals(String departure) {
		return Arrivals.of(LocalDateTime.parse(departure), BERLIN, 20, LENGTH, List.of());
	}

	private static Destination place(String id, PoiType type, @Nullable String openingHours, double meters) {
		return new Destination(id, type, id, openingHours, LINE.getFirst(), meters);
	}

	private void everywhere(Function<RideSection, @Nullable SectionWeather> values) {
		when(weather.find(anyList(), any(), anyBoolean())).thenAnswer(call -> result(call.getArgument(0), values));
	}

	private static RouteWeather.Result result(List<RideSection> sections, Function<RideSection, @Nullable SectionWeather> values) {
		return new RouteWeather.Result(sections.stream().map(section -> Optional.ofNullable(values.apply(section))).toList(), Instant.EPOCH);
	}

	private static SectionWeather weather(double rain, double wind, double gusts, double uv, boolean thunderstorm) {
		return new SectionWeather(rain, 50, thunderstorm, wind, 270, gusts, uv, Wind.TAIL, Wind.TAIL);
	}
}
