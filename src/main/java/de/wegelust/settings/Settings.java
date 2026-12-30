package de.wegelust.settings;

import de.wegelust.routing.Bike;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * What the user has chosen to be a pause and a climb, and how fast they usually are.
 *
 * @param pauseMinutes            shorter stops are not listed, but still are no riding time
 * @param climbMinLengthMeters    shorter climbs are not listed
 * @param climbMinGradientPercent average gradient of a climb
 * @param roadSpeed               average in km/h including climbs, for tours without their own speed
 * @param gravelSpeed             the same for the other bike
 */
public record Settings(@Min(1) @Max(120) int pauseMinutes,
					   @Min(200) @Max(10_000) int climbMinLengthMeters,
					   @DecimalMin("1") @DecimalMax("20") double climbMinGradientPercent,
					   @DecimalMin("5") @DecimalMax("60") double roadSpeed,
					   @DecimalMin("5") @DecimalMax("60") double gravelSpeed) {

	public static final Settings DEFAULTS = new Settings(5, 500, 3, 25, 18);

	public double speed(Bike bike) {
		return switch (bike) {
			case ROAD -> roadSpeed;
			// the others have no own speed yet, that of the gravel bike is closer
			case GRAVEL, MTB, TOURING -> gravelSpeed;
		};
	}
}
