package de.wegelust.settings;

import de.wegelust.poi.PoiType;
import de.wegelust.routing.DayLimits;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/** What the user has chosen last, to start with it the next time. */
public record Remembered(MapChoice map, TripForm trip, SupplyChoice supply, AchievementChoice achievements) {

	public enum BaseMap {
		STANDARD, SATELLITE
	}

	/** Which rides the heatmap shows. */
	public enum Heatmap {
		OFF, ALL, ROAD, GRAVEL, MTB
	}

	/** The opacities are in percent. A layer is hidden with its own switch, so none of them is 0. */
	public record MapChoice(@NotNull BaseMap baseMap, boolean cycleRoutes, @Min(10) @Max(100) int cycleRoutesOpacity,
							boolean mtbTrails, @Min(10) @Max(100) int mtbTrailsOpacity,
							boolean hillshading, @Min(10) @Max(100) int hillshadingOpacity,
							boolean contours, @Min(10) @Max(100) int contoursOpacity, boolean terrain,
							@NotNull Heatmap heatmap) {
	}

	/**
	 * Supplies while planning a route.
	 *
	 * @param visible whether they are shown along the route
	 * @param types   may be empty, then nothing is found
	 */
	public record SupplyChoice(@NotNull Boolean visible, @NotNull Set<PoiType> types) {
	}

	/** @param animation whether the heart moves */
	public record AchievementChoice(@NotNull Boolean animation) {
	}

	/** @param label its name, if it was found by that */
	public record Place(@DecimalMin("-180") @DecimalMax("180") double lon, @DecimalMin("-90") @DecimalMax("90") double lat,
						@Nullable @Size(max = 200) String label) {
	}

	/**
	 * The form for trips of several days. It may be incomplete, that is only checked when the trip is calculated.
	 *
	 * @param supply whether supplies matter. Their options are kept if not.
	 */
	public record TripForm(@Nullable @Valid Place start, @Nullable @Valid Place destination,
						   @Min(2) @Max(21) int days, @Min(0) @Max(19) int restDays, @NotNull @Valid DayLimits limits,
						   @NotNull Set<PoiType> lodgingTypes, @Min(50) @Max(5000) int lodgingDistanceMeters,
						   boolean supply, @NotNull Set<PoiType> supplyTypes,
						   @Min(50) @Max(5000) int supplyDistanceMeters, @Min(5000) @Max(300_000) int supplyGapMeters) {
	}
}
