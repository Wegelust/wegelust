package de.wegelust.tour;

import de.wegelust.routing.Bike;
import de.wegelust.routing.RouteMode;

import java.time.OffsetDateTime;

public record TourSummary(long id, String name, RouteMode mode, Bike bike, double distanceMeters,
						  double ascentMeters, OffsetDateTime updatedAt) {
}
