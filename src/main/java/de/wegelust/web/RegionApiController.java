package de.wegelust.web;

import de.wegelust.region.CoveredArea;
import de.wegelust.region.CoveredArea.CoveredRegion;
import de.wegelust.region.RegionMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Tells where there are places. */
@RestController
@RequestMapping("/api")
class RegionApiController {

	private final RegionMap regions;

	RegionApiController(RegionMap regions) {
		this.regions = regions;
	}

	@GetMapping("/regions/covered")
	Covered covered() {
		CoveredArea covered = regions.area();
		return new Covered(covered.regions(), LineJson.multiPolygon(covered.polygons()));
	}

	/** @param area all regions together, as GeoJSON */
	record Covered(List<CoveredRegion> regions, Map<String, Object> area) {
	}
}
