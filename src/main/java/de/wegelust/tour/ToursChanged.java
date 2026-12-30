package de.wegelust.tour;

/** Published after tours of a user have been added or removed, or their line has changed. */
public record ToursChanged(long userId) {
}
