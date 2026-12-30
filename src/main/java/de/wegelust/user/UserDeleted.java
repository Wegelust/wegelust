package de.wegelust.user;

/** Published after a user and everything that belongs to them has been deleted. */
public record UserDeleted(long userId) {
}
