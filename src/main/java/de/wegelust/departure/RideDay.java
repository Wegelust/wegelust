package de.wegelust.departure;

/**
 * A day on which the bike is ridden.
 *
 * @param number     position in the whole trip, days of rest are counted as well
 * @param fromMeters distance from the start of the route
 * @param toMeters   distance from the start of the route
 */
public record RideDay(int number, double fromMeters, double toMeters) {
}
