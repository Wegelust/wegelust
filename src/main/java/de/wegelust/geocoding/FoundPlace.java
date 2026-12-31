package de.wegelust.geocoding;

import org.jspecify.annotations.Nullable;

/**
 * A place that matches a search.
 *
 * @param name    for example "Mannheim Hauptbahnhof" or "Kaiserstraße 50"
 * @param details where it is, for example "Willy-Brandt-Platz, Mannheim". Empty if there is nothing to add.
 * @param kind    what it is, null if that is not worth mentioning
 * @param label   the name of the waypoint, which also has to be understood without the details
 */
public record FoundPlace(String name, String details, @Nullable String kind, String label, double lon, double lat) {
}
