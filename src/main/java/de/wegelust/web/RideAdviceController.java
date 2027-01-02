package de.wegelust.web;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import de.wegelust.WegelustProperties;
import de.wegelust.advice.Advice;
import de.wegelust.advice.Advice.Quiet;
import de.wegelust.advice.Advice.WeatherState;
import de.wegelust.advice.DepartureDays;
import de.wegelust.advice.Destination;
import de.wegelust.advice.Hint;
import de.wegelust.advice.PlaceOnTime;
import de.wegelust.advice.RideAdvice;
import de.wegelust.advice.WindStretch;
import de.wegelust.departure.Arrivals;
import de.wegelust.departure.Daylight;
import de.wegelust.departure.Daylight.Light;
import de.wegelust.departure.DepartureTime;
import de.wegelust.departure.RideDay;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.OpeningHours.State;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.user.SignedInUser;
import de.wegelust.weather.AreaWeather;
import de.wegelust.weather.AreaWeather.Grid;
import de.wegelust.weather.RainLevel;
import de.wegelust.weather.RouteWeather.SectionWeather;
import de.wegelust.weather.RouteWeather.Wind;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** What is important during a ride, and the weather on the map. The departure is never stored. */
@RestController
@RequestMapping("/api")
class RideAdviceController {

	/** In years. Nobody plans further ahead, and the calendar ends somewhere. */
	private static final int MAX_AHEAD = 5;

	private final RideAdvice advice;
	private final AreaWeather area;
	private final SettingsRepository settings;
	private final WorkLimit limit;
	private final ZoneId zone;

	RideAdviceController(RideAdvice advice, AreaWeather area, SettingsRepository settings, WorkLimit limit, WegelustProperties properties) {
		this.advice = advice;
		this.area = area;
		this.settings = settings;
		this.limit = limit;
		this.zone = properties.timeZone();
	}

	@PostMapping("/ride-advice")
	AdviceResponse advise(@AuthenticationPrincipal SignedInUser user, HttpSession session, @Valid @RequestBody AdviceRequest request) {
		return limit.run(user, session.getId(), () -> advise(user, request));
	}

	private AdviceResponse advise(SignedInUser user, AdviceRequest request) {
		ZonedDateTime now = ZonedDateTime.now(zone);
		Ride ride = ride(request.ride(), now);
		List<Destination> destinations = new ArrayList<>();
		for (StopRequest stop : request.stops()) {
			if (stop.place() != null) {
				destinations.add(destination(stop.place(), stop.meters()));
			}
		}
		request.places().forEach(place -> destinations.add(destination(place, null)));

		boolean weatherWanted = settings.isWeatherWanted(user.id());
		Advice result = advice.of(ride.line(), ride.arrivals(), destinations, now, weatherWanted, user.isDemo());
		return new AdviceResponse(ride.departure(), !ride.departure().equals(request.ride().departure()),
			advice.departureDays(now, weatherWanted),
			ride.arrivals().days().stream().map(day -> DayResponse.of(day, ride.arrivals())).toList(),
			request.stops().stream().map(stop -> Arrival.of(ride.arrivals(), stop.meters())).toList(),
			result.places().stream().map(PlaceResponse::of).toList(),
			result.hints().stream().map(HintResponse::of).toList(),
			result.course().stream().map(PartResponse::of).toList(),
			result.wind().stream().map(WindResponse::of).toList(),
			result.sun().stream().map(SunResponse::of).toList(),
			result.quiet(), result.weather(), result.availableFrom(), result.fetched(), Levels.ALL);
	}

	/** Only when somebody looks at the weather, because it needs much more requests than the route itself. */
	@PostMapping("/weather-area")
	AreaResponse findArea(@AuthenticationPrincipal SignedInUser user, HttpSession session, @Valid @RequestBody RideRequest request) {
		return limit.run(user, session.getId(), () -> findArea(user, request));
	}

	private AreaResponse findArea(SignedInUser user, RideRequest request) {
		ZonedDateTime now = ZonedDateTime.now(zone);
		Ride ride = ride(request, now);
		if (!settings.isWeatherWanted(user.id())) {
			return AreaResponse.NOTHING;
		}
		Arrivals arrivals = ride.arrivals();
		RideDay last = arrivals.days().getLast();
		return area.find(ride.line(), arrivals.start(arrivals.days().getFirst()).toInstant(), arrivals.at(last, last.toMeters()).toInstant(),
				now.toInstant(), user.isDemo())
			.map(AreaResponse::of).orElse(AreaResponse.NOTHING);
	}

	private Ride ride(RideRequest request, ZonedDateTime now) {
		List<Coordinate> line = request.coordinates().stream().map(Coordinate::fromArray).toList();
		if (Geo.isTooLong(line)) {
			throw new IllegalArgumentException("The route is too long");
		}
		if (request.departure() != null && request.departure().isAfter(now.toLocalDateTime().plusYears(MAX_AHEAD))) {
			throw new IllegalArgumentException("The departure is too far away");
		}
		LocalDateTime departure = DepartureTime.of(request.departure(), now.toLocalDateTime());
		return new Ride(line, departure, Arrivals.of(departure, zone, request.speed(), Geo.length(line),
			request.days().stream().map(day -> new RideDay(day.number(), day.from(), day.to())).toList()));
	}

	private static Destination destination(RememberedPoi place, @Nullable Double meters) {
		return new Destination(place.id(), place.type(), place.name(), place.openingHours(),
			new Coordinate(place.lon(), place.lat(), null), meters);
	}

	private static double round(double value) {
		return Math.round(value * 10) / 10.0;
	}

	private record Ride(List<Coordinate> line, LocalDateTime departure, Arrivals arrivals) {
	}

	/**
	 * @param departure null for a suggestion
	 * @param days      empty unless it is a trip of several days
	 */
	record RideRequest(@NotNull @Size(min = 2, max = 200_000) List<double[]> coordinates, @Nullable LocalDateTime departure,
					   @NotNull @DecimalMin("5") @DecimalMax("60") Double speed,
					   @NotNull @Size(max = RouteApiController.MAX_WAYPOINTS) @JsonSetter(contentNulls = Nulls.FAIL) List<@Valid DayRequest> days) {
	}

	/** @param number days of rest are counted as well */
	record DayRequest(@Min(1) @Max(1_000) int number, @Min(0) @Max(100_000_000) double from, @Min(0) @Max(100_000_000) double to) {
	}

	/**
	 * @param stops  in the order of the route
	 * @param places the route does not lead to them
	 */
	record AdviceRequest(@NotNull @Valid RideRequest ride,
						 @NotNull @Size(max = RouteApiController.MAX_WAYPOINTS) @JsonSetter(contentNulls = Nulls.FAIL) List<@Valid StopRequest> stops,
						 @NotNull @Size(max = 200) @JsonSetter(contentNulls = Nulls.FAIL) List<@Valid RememberedPoi> places) {
	}

	record StopRequest(@Min(0) @Max(100_000_000) double meters, @Nullable @Valid RememberedPoi place) {
	}

	/**
	 * All times are in the time zone of this server.
	 *
	 * @param suggested whether another departure is used than the one in the request
	 * @param arrivals  one for each stop
	 */
	record AdviceResponse(LocalDateTime departure, boolean suggested, DepartureDays departureDays, List<DayResponse> days, List<Arrival> arrivals, List<PlaceResponse> places,
						  List<HintResponse> hints, List<PartResponse> course, List<WindResponse> wind, List<SunResponse> sun, @Nullable Quiet quiet, WeatherState weather,
						  @Nullable LocalDate availableFrom, @Nullable Instant fetched, Levels levels) {
	}

	record Arrival(int day, LocalDateTime time) {

		static Arrival of(Arrivals arrivals, double meters) {
			return new Arrival(arrivals.dayAt(meters).number(), arrivals.at(meters).toLocalDateTime());
		}
	}

	record DayResponse(int number, double from, double to, LocalDateTime start, LocalDateTime end) {

		static DayResponse of(RideDay day, Arrivals arrivals) {
			return new DayResponse(day.number(), day.fromMeters(), day.toMeters(), arrivals.start(day).toLocalDateTime(),
				arrivals.at(day, day.toMeters()).toLocalDateTime());
		}
	}

	record PlaceResponse(String id, @Nullable String name, LocalDateTime arrival, double meters, State state, @Nullable String openingHours,
						 @Nullable LocalDateTime since, @Nullable LocalDateTime until) {

		static PlaceResponse of(PlaceOnTime place) {
			return new PlaceResponse(place.id(), place.name(), place.arrival().toLocalDateTime(), place.meters(), place.state(),
				place.openingHours(), place.since(), place.until());
		}
	}

	record HintResponse(Hint.Kind kind, int day, LocalDateTime start, LocalDateTime end, double from, double to, double meters, @Nullable Double value,
						@Nullable Wind wind, @Nullable PlaceResponse place, boolean trend, boolean visible) {

		static HintResponse of(Hint hint) {
			return new HintResponse(hint.kind(), hint.day(), hint.from().toLocalDateTime(), hint.to().toLocalDateTime(), hint.fromMeters(),
				hint.toMeters(), hint.meters(), hint.value(), hint.wind(), hint.place() == null ? null : PlaceResponse.of(hint.place()),
				hint.trend(), hint.visible());
		}
	}

	/** @param instant when it begins, to find the weather of the area */
	record PartResponse(int day, double from, double to, LocalDateTime start, Instant instant, Light light, @Nullable WeatherResponse weather) {

		static PartResponse of(Advice.Part part) {
			return new PartResponse(part.section().day().number(), part.section().fromMeters(), part.section().toMeters(),
				part.section().start().toLocalDateTime(), part.section().start().toInstant(), part.light(),
				part.weather() == null ? null : WeatherResponse.of(part.weather()));
		}
	}

	/** @param probability of rain in percent, null if it is not known */
	record WeatherResponse(double rain, @Nullable Double probability, boolean thunderstorm, double wind, double windDirection, double gusts,
						   Wind effect) {

		static WeatherResponse of(SectionWeather weather) {
			return new WeatherResponse(round(weather.rain()), Double.isNaN(weather.probability()) ? null : weather.probability(),
				weather.thunderstorm(), round(weather.wind()), weather.windDirection(), round(weather.gusts()), weather.effect());
		}
	}

	/** @param gusts in km/h */
	record WindResponse(int day, double from, double to, Wind effect, double gusts) {

		static WindResponse of(WindStretch stretch) {
			return new WindResponse(stretch.day(), stretch.fromMeters(), stretch.toMeters(), stretch.wind(), round(stretch.gusts()));
		}
	}

	record SunResponse(int day, boolean sunrise, double meters, LocalDateTime time) {

		static SunResponse of(Daylight.Change change) {
			return new SunResponse(change.day().number(), change.sunrise(), change.meters(), change.time().toLocalDateTime());
		}
	}

	/** @param grid null if the weather is not known, or not wanted */
	record AreaResponse(@Nullable Grid grid, Levels levels) {

		static final AreaResponse NOTHING = new AreaResponse(null, Levels.ALL);

		static AreaResponse of(Grid grid) {
			return new AreaResponse(grid, Levels.ALL);
		}
	}

	/** From which on rain is light, needs a jacket or is heavy, in mm per hour, and from which on gusts are strong, in km/h. */
	record Levels(double light, double jacket, double heavy, double gusts) {

		static final Levels ALL = new Levels(RainLevel.LIGHT, RainLevel.JACKET, RainLevel.HEAVY, RideAdvice.STRONG_GUSTS);
	}
}
