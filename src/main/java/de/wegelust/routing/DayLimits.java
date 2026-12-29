package de.wegelust.routing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** How long and hilly each day of a trip should be at most. */
public record DayLimits(@Min(10_000) @Max(400_000) int distanceMeters, @Min(100) @Max(10_000) int ascentMeters) {
}
