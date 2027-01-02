package de.wegelust.advice;

import de.wegelust.departure.Daylight;
import de.wegelust.departure.Daylight.Light;
import de.wegelust.departure.RideSection;
import de.wegelust.weather.RouteWeather.SectionWeather;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * @param hints         day by day, within a day the most dangerous one first
 * @param places        all of them, also those without a hint
 * @param course        of light and weather along the route
 * @param wind          in a few stretches
 * @param quiet         null if there are hints or if the weather is not completely known
 * @param weather       whether it is known
 * @param availableFrom when there will be a forecast for the part that is too far away, null if there is none
 * @param fetched       how old the forecast is, null without any
 */
public record Advice(List<Hint> hints, List<PlaceOnTime> places, List<Part> course, List<WindStretch> wind, List<Daylight.Change> sun, @Nullable Quiet quiet,
					 WeatherState weather, @Nullable LocalDate availableFrom, @Nullable Instant fetched) {

	/** @param weather null if it is not known */
	public record Part(RideSection section, Light light, @Nullable SectionWeather weather) {
	}

	/** What can be said when there is nothing to care about. */
	public record Quiet(boolean dry, boolean littleWind) {
	}

	public enum WeatherState {
		KNOWN,
		/** Only for a part of the route, although it is near enough. */
		INCOMPLETE,
		/** The provider does not answer, or too much has been requested. */
		UNAVAILABLE,
		TOO_EARLY,
		/** The user does not want it. */
		OFF,
		/** Nobody gets any. */
		DISABLED
	}
}
