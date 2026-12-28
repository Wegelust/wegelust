package de.radtour.tour;

import de.radtour.routing.BikeProfile;
import de.radtour.routing.RouteMode;
import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;

public record TourSummary(long id, String name, RouteMode mode, @Nullable BikeProfile profile, double distanceMeters,
						  double ascentMeters, OffsetDateTime updatedAt) {
}
