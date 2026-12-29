package de.wegelust.highlight;

/**
 * A highlight that somebody else has shared.
 *
 * @param key      the id as a number
 * @param reported whether the user has already told that something is wrong
 */
public record SharedHighlight(long key, Highlight highlight, boolean reported) {
}
