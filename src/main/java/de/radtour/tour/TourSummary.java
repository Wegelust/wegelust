package de.radtour.tour;

import de.radtour.routing.Bike;
import de.radtour.routing.RouteMode;

import java.time.OffsetDateTime;

public record TourSummary(long id, String name, RouteMode mode, Bike bike, double distanceMeters,
						  double ascentMeters, OffsetDateTime updatedAt) {
}
