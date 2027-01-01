package de.wegelust.settings;

import de.wegelust.poi.PoiType;
import de.wegelust.routing.DayLimits;
import de.wegelust.suggestion.Criteria;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;

/** What the user has chosen last, to start with it the next time. */
public record Remembered(MapChoice map, TripForm trip, SupplyChoice supply, LoopForm loop, AchievementChoice achievements) {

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
	 * @param stops   where suggested round trips should lead to supplies
	 */
	public record SupplyChoice(@NotNull Boolean visible, @NotNull Set<PoiType> types, @NotNull @Size(max = 10) List<@Valid Stop> stops) {
	}

	/**
	 * @param type  null if any of the usual ones is fine
	 * @param moved whether the user has chosen its position. Otherwise the stops are spread evenly.
	 */
	public record Stop(@Min(1) @Max(300) int km, @Nullable PoiType type, @NotNull Boolean moved) {
	}

	/**
	 * The form for suggested round trips.
	 *
	 * @param mtbDistanceMeters the length with a mountain bike, which usually is shorter
	 * @param ascentMeters      null if any ascent is fine
	 */
	public record LoopForm(@Min(5_000) @Max(300_000) int distanceMeters, @Min(5_000) @Max(300_000) int mtbDistanceMeters,
						   @Min(500) @Max(100_000) int distanceToleranceMeters, @Nullable @Min(0) @Max(10_000) Integer ascentMeters,
						   @Min(10) @Max(5_000) int ascentToleranceMeters, Criteria.@NotNull Ways ways) {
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
