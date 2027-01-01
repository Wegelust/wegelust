package de.wegelust.web;

import de.wegelust.geo.Area;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiService;
import de.wegelust.poi.PoiType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/** Places along a line or in an area. */
@RestController
@RequestMapping("/api")
class PoiApiController {

	private final PoiService pois;

	PoiApiController(PoiService pois) {
		this.pois = pois;
	}

	@PostMapping("/pois")
	PoiService.Result pois(@Valid @RequestBody PoiRequest request) {
		List<Coordinate> line = request.coordinates().stream().map(Coordinate::fromArray).toList();
		if (Geo.isTooLong(line)) {
			throw new IllegalArgumentException("The line is too long");
		}
		return pois.findAlong(line, request.types(), request.maxDistanceMeters(),
			request.maxGapMeters() == null ? Integer.MAX_VALUE : request.maxGapMeters());
	}

	@PostMapping("/pois/area")
	PoiService.AreaResult poisInArea(@Valid @RequestBody AreaRequest request) {
		return pois.findIn(new Area(request.west(), request.south(), request.east(), request.north()), request.types(),
			Coordinate.fromArray(request.center()));
	}

	/** @param center the places closest to it come first */
	record AreaRequest(double west, double south, double east, double north, @NotNull double[] center,
					   @NotNull @Size(min = 1) Set<PoiType> types) {
	}

	/** @param maxGapMeters null if gaps do not matter */
	record PoiRequest(@NotNull @Size(min = 2, max = 200_000) List<double[]> coordinates,
					  @NotNull @Size(min = 1) Set<PoiType> types,
					  @Min(50) @Max(5000) int maxDistanceMeters,
					  @Nullable @Min(1000) @Max(500_000) Integer maxGapMeters) {
	}
}
