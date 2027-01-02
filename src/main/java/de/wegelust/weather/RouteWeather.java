package de.wegelust.weather;

import de.wegelust.departure.RideSection;
import de.wegelust.weather.Forecast.Weather;
import de.wegelust.weather.Quota.Purpose;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** The weather during a ride, always for the time when the rider is there. */
@Component
public class RouteWeather {

	/** In km/h. Less is hardly noticed on a bike. */
	private static final double NOTICEABLE_WIND = 8;

	private final Forecasts forecasts;

	RouteWeather(Forecasts forecasts) {
		this.forecasts = forecasts;
	}

	/** Otherwise nobody gets any weather. */
	public boolean isEnabled() {
		return forecasts.isEnabled();
	}

	/** In the order of the sections, empty if there is no forecast for it. */
	public Result find(List<RideSection> sections, Instant now, boolean demo) {
		// later ones are not known by any cell, so they do not have to be loaded
		Instant end = endOfForecast(now);
		Map<WeatherCell, Forecast> found = forecasts.find(sections.stream()
			.filter(section -> section.middle().toInstant().isBefore(end))
			.map(section -> WeatherCell.of(section.place())).collect(Collectors.toSet()), demo, Purpose.ROUTE);
		List<Optional<SectionWeather>> weather = sections.stream()
			.map(section -> Optional.ofNullable(found.get(WeatherCell.of(section.place())))
				.flatMap(forecast -> forecast.at(section.middle().toInstant()))
				.map(values -> of(section, values)))
			.toList();
		return new Result(weather, found.values().stream().map(Forecast::fetched).min(Instant::compareTo).orElse(null));
	}

	/** Days begin in UTC there. */
	public static Instant endOfForecast(Instant now) {
		return now.truncatedTo(ChronoUnit.DAYS).plus(Duration.ofDays(Forecasts.DAYS)).minus(Duration.ofHours(1));
	}

	/** The last day that is part of the forecast until its end. */
	public static LocalDate lastDay(ZonedDateTime now) {
		return endOfForecast(now.toInstant()).atZone(now.getZone()).toLocalDate().minusDays(1);
	}

	static SectionWeather of(RideSection section, Weather weather) {
		double direction = Math.toRadians(weather.windDirection());
		// the direction is where the wind comes from, so it is from the front if somebody rides there
		double front = Math.sin(direction) * section.east() + Math.cos(direction) * section.north();
		double right = Math.sin(direction) * section.north() - Math.cos(direction) * section.east();
		Wind effect = kind(weather.wind() * front, weather.wind() * right);
		return new SectionWeather(weather.rain(), weather.probability(), weather.thunderstorm(), weather.wind(), weather.windDirection(),
			weather.gusts(), weather.uv(), effect,
			// gusts come from somewhere as well if the wind usually is weak
			effect != Wind.CALM ? effect : Math.abs(front) < Math.abs(right) ? side(right) : front > 0 ? Wind.HEAD : Wind.TAIL);
	}

	private static Wind kind(double front, double right) {
		if (front >= NOTICEABLE_WIND) {
			return Wind.HEAD;
		}
		if (front <= -NOTICEABLE_WIND) {
			return Wind.TAIL;
		}
		return Math.abs(right) >= NOTICEABLE_WIND ? side(right) : Wind.CALM;
	}

	private static Wind side(double right) {
		return right > 0 ? Wind.RIGHT : Wind.LEFT;
	}

	/** How the wind feels for the rider. */
	public enum Wind {
		HEAD, TAIL,
		/** From this side of the rider. */
		LEFT, RIGHT,
		/** Too little, or from everywhere because of the curves. */
		CALM
	}

	/**
	 * @param rain          in mm per hour
	 * @param probability   of rain in percent, NaN if it is not known
	 * @param wind          in km/h
	 * @param windDirection in degrees, where it comes from
	 * @param gusts         in km/h
	 * @param gustsFrom     never calm
	 */
	public record SectionWeather(double rain, double probability, boolean thunderstorm, double wind, double windDirection, double gusts,
								 double uv, Wind effect, Wind gustsFrom) {
	}

	/** @param fetched when the oldest of the forecasts was loaded, null without any */
	public record Result(List<Optional<SectionWeather>> sections, @Nullable Instant fetched) {
	}
}
