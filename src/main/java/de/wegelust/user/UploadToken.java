package de.wegelust.user;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/** That a user has a token for sending rides. The token itself is only known to them. */
public record UploadToken(Instant createdAt, @Nullable Instant lastUsedAt) {
}
