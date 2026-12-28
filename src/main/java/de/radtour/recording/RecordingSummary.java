package de.radtour.recording;

import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;

/** @param movingSeconds without stops, null if the file had no times */
public record RecordingSummary(long id, String name, @Nullable OffsetDateTime startedAt, double distanceMeters,
							   double ascentMeters, @Nullable Long movingSeconds) {
}
