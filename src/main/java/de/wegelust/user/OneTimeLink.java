package de.wegelust.user;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * @param note   whom an invitation is for, as a note of the admin
 * @param role   of the account that an invitation creates
 * @param userId whose password can be changed, or the account that an invitation has led to
 */
public record OneTimeLink(long id, Kind kind, @Nullable String note, @Nullable Role role, Instant createdAt, Instant expiresAt,
						  @Nullable Instant usedAt, @Nullable Long userId) {

	public boolean isExpired() {
		return !expiresAt.isAfter(Instant.now());
	}

	public enum Kind {
		INVITATION, PASSWORD
	}
}
