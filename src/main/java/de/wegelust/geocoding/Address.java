package de.wegelust.geocoding;

/**
 * Where a position is.
 *
 * @param text for example "Kaiserstraße 50, Karlsruhe", without a number if there is no house
 */
public record Address(String text, FoundPlace street) {
}
