package de.wegelust.advice;

import de.wegelust.poi.OpeningHours.State;
import org.jspecify.annotations.Nullable;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;

/**
 * A place when the rider gets there.
 *
 * @param openingHours as OpenStreetMap tells them, so that everybody can check them
 * @param since        when it has opened or closed on that day, null if it is not known
 * @param until        the next change, null if it is not known
 */
public record PlaceOnTime(String id, @Nullable String name, ZonedDateTime arrival, double meters, State state, @Nullable String openingHours,
						  @Nullable LocalDateTime since, @Nullable LocalDateTime until) {
}
