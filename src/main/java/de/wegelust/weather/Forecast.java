package de.wegelust.weather;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * The weather of a cell, hour by hour. Values that are missing are NaN.
 *
 * @param start         the first hour
 * @param rain          in mm during the hour before
 * @param probability   of rain during the hour before, in percent
 * @param code          of the WMO
 * @param wind          in km/h, 10 m above the ground
 * @param windDirection in degrees, where it comes from
 * @param gusts         in km/h, the strongest during the hour before
 */
public record Forecast(Instant start, Instant fetched, double[] rain, double[] probability, double[] code, double[] wind,
					   double[] windDirection, double[] gusts, double[] uv) {

	private static final int THUNDERSTORM = 95;

	/** Empty if the time is not part of the forecast. */
	public Optional<Weather> at(Instant time) {
		double hours = Duration.between(start, time).toMillis() / 3_600_000.0;
		int before = (int) Math.floor(hours);
		if (before < 0 || before + 1 >= rain.length) {
			return Optional.empty();
		}
		int nearest = (int) Math.round(hours);
		if (Double.isNaN(rain[before + 1]) || Double.isNaN(wind[nearest]) || Double.isNaN(windDirection[nearest])) {
			return Optional.empty();
		}
		return Optional.of(new Weather(rain[before + 1], probability[before + 1],
			code[before] >= THUNDERSTORM || code[before + 1] >= THUNDERSTORM,
			wind[nearest], windDirection[nearest], Double.isNaN(gusts[before + 1]) ? wind[nearest] : gusts[before + 1],
			Double.isNaN(uv[nearest]) ? 0 : uv[nearest]));
	}

	/** Index of an hour, which may be outside. */
	int indexOf(Instant hour) {
		return (int) Duration.between(start, hour).toHours();
	}

	/** @param probability of rain in percent, NaN if it is not known */
	public record Weather(double rain, double probability, boolean thunderstorm, double wind, double windDirection, double gusts, double uv) {
	}
}
