package de.wegelust.garmin;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;

/**
 * That a user has entered an API key. The key itself is never shown again.
 *
 * @param expiresOn     as entered by the user
 * @param lastFetchedAt when rides have been fetched with this key the last time, even if not all of them
 */
public record GarminAccount(@Nullable LocalDate expiresOn, @Nullable Instant lastFetchedAt, Instant createdAt) {
}
