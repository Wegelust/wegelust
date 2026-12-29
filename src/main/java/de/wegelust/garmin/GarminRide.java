package de.wegelust.garmin;

import de.wegelust.routing.Bike;
import org.jspecify.annotations.Nullable;

/**
 * A ride in the list of Garmin Connect.
 *
 * @param located whether it has a position, unlike rides on a trainer
 */
record GarminRide(long id, @Nullable String name, Bike bike, boolean located) {
}
