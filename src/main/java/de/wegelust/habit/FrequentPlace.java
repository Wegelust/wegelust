package de.wegelust.habit;

import org.jspecify.annotations.Nullable;

/**
 * A place where many rides of a user start or end.
 *
 * @param name    for example "Zuhause" or the name of the street
 * @param details where it is, empty if that is not known
 * @param kind    why it is suggested, null if the name already tells that
 * @param label   the name of the waypoint. It is stored with the tour, which others may see, so it never tells that somebody
 *                lives there. Null if the street is not known.
 */
public record FrequentPlace(String name, String details, @Nullable String kind, @Nullable String label, double lon, double lat) {
}
