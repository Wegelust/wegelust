package de.wegelust.poi;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** A place that belongs to tours, either remembered next to the route or as one of its waypoints. */
public record RememberedPoi(
	@NotBlank @Size(max = 100) String id,
	@NotNull PoiType type,
	@Nullable @Size(max = 255) String name,
	@Nullable @Size(max = 255) String openingHours,
	@Nullable @Size(max = 500) @Pattern(regexp = "(?i)https?://\\S+") String website,
	@DecimalMin("-180") @DecimalMax("180") double lon,
	@DecimalMin("-90") @DecimalMax("90") double lat
) {
}
