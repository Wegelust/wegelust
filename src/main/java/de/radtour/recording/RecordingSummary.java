package de.radtour.recording;

import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;

public record RecordingSummary(long id, String name, @Nullable OffsetDateTime startedAt, double distanceMeters,
							   double ascentMeters) {
}
