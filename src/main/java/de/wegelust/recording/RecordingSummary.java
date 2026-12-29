package de.wegelust.recording;

import de.wegelust.routing.Bike;
import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;

/** @param movingSeconds without stops, null if the file had no times */
public record RecordingSummary(long id, String name, Bike bike, @Nullable OffsetDateTime startedAt,
							   double distanceMeters, double ascentMeters, @Nullable Long movingSeconds) {
}
