package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * A point the route has to pass.
 *
 * @param label name of a place that is nothing but a name
 * @param poiId refers to a place such as a supermarket, which has its own name
 * @param nights only for trips of several days: 0 if it is passed, 1 to stay overnight, each further one is a day of rest
 */
public record Waypoint(
	@DecimalMin("-180") @DecimalMax("180") double lon,
	@DecimalMin("-90") @DecimalMax("90") double lat,
	@Nullable @Size(max = 200) String label,
	@Nullable @Size(max = 100) String poiId,
	@Nullable @Min(0) @Max(MAX_NIGHTS) Integer nights
) {

	public static final int MAX_NIGHTS = 30;

	/** Waypoints that were saved before there were nights do not have any. */
	public Waypoint {
		nights = Objects.requireNonNullElse(nights, 0);
	}

	public Waypoint(double lon, double lat, @Nullable String label, @Nullable String poiId) {
		this(lon, lat, label, poiId, 0);
	}

	/** Nothing but a position. */
	public static Waypoint of(Coordinate position) {
		return new Waypoint(position.lon(), position.lat(), null, null);
	}

	public Coordinate toCoordinate() {
		return new Coordinate(lon, lat);
	}
}
