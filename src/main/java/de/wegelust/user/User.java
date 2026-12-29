package de.wegelust.user;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

public record User(long id, String username, Role role, boolean locked, Instant createdAt, @Nullable Instant lastLoginAt) {
}
