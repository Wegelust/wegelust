package de.wegelust.region;

import de.wegelust.geo.Coordinate;
import de.wegelust.trail.TrailCoverage;
import org.springframework.stereotype.Component;

import java.util.List;

/** The areas of all regions that have been imported since there are trails. */
@Component
class RegionTrailCoverage implements TrailCoverage {

	private final RegionRepository regions;

	RegionTrailCoverage(RegionRepository regions) {
		this.regions = regions;
	}

	@Override
	public State at(Coordinate point) {
		// the area of a region is not known before its first import, so it may be this one
		List<RegionRepository.Area> areas = regions.findAreas().stream()
			.filter(area -> area.outline() == null || Outline.parse(area.outline()).contains(point)).toList();
		if (areas.stream().anyMatch(RegionRepository.Area::withTrails)) {
			return State.KNOWN;
		}
		return areas.stream().anyMatch(RegionRepository.Area::importing) ? State.IMPORTING : State.MISSING;
	}
}
