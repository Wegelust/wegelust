package de.radtour.routing;

import de.radtour.geo.Coordinate;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * A point the route has to pass.
 *
 * @param label name of a place that is nothing but a name
 * @param poiId refers to a place such as a supermarket, which has its own name
 */
public record Waypoint(
	@DecimalMin("-180") @DecimalMax("180") double lon,
	@DecimalMin("-90") @DecimalMax("90") double lat,
	@Nullable @Size(max = 200) String label,
	@Nullable @Size(max = 100) String poiId
) {

	public Coordinate toCoordinate() {
		return new Coordinate(lon, lat);
	}
}
