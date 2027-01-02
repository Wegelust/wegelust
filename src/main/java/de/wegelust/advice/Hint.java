package de.wegelust.advice;

import de.wegelust.weather.RouteWeather.Wind;
import org.jspecify.annotations.Nullable;

import java.time.ZonedDateTime;

/**
 * Something that matters during a ride.
 *
 * @param day        number of the day in the trip
 * @param from       when it begins, or the arrival at a place
 * @param to         the same as from for a place
 * @param fromMeters distance from the start
 * @param toMeters   distance from the start
 * @param meters     where it matters most
 * @param value      the strongest one, in the usual unit of the kind, null without any
 * @param wind       where gusts come from, otherwise null
 * @param place      where the rider arrives, null if it is not about a place
 * @param trend      whether the forecast is for a day so far away that it is not reliable
 * @param visible    false for what is only shown on request
 */
public record Hint(Kind kind, int day, ZonedDateTime from, ZonedDateTime to, double fromMeters, double toMeters, double meters,
				   @Nullable Double value, @Nullable Wind wind, @Nullable PlaceOnTime place, boolean trend, boolean visible) {

	Hint show() {
		return new Hint(kind, day, from, to, fromMeters, toMeters, meters, value, wind, place, trend, true);
	}

	Hint withWind(Wind from) {
		return new Hint(kind, day, this.from, to, fromMeters, toMeters, meters, value, from, place, trend, visible);
	}

	/** The most dangerous one first. */
	public enum Kind {
		THUNDERSTORM, GUSTS,
		/** The ride ends after sunset. */
		LIGHT_EVENING,
		/** The ride begins before sunrise. */
		LIGHT_MORNING,
		/** It is dark all the time. */
		LIGHT_ALWAYS,
		RAIN, LATE_ARRIVAL, CLOSED, UV
	}
}
