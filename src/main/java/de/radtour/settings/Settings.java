package de.radtour.settings;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * What the user has chosen to be a pause and a climb.
 *
 * @param pauseMinutes            shorter stops are not listed, but still are no riding time
 * @param climbMinLengthMeters    shorter climbs are not listed
 * @param climbMinGradientPercent average gradient of a climb
 */
public record Settings(@Min(1) @Max(120) int pauseMinutes,
					   @Min(200) @Max(10_000) int climbMinLengthMeters,
					   @DecimalMin("1") @DecimalMax("20") double climbMinGradientPercent) {

	public static final Settings DEFAULTS = new Settings(5, 500, 3);
}
