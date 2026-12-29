package de.wegelust.region;

import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiCoverage;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/** The areas of all regions that have been imported. */
@Component
class RegionCoverage implements PoiCoverage {

	private final RegionRepository regions;
	private volatile @Nullable List<Outline> outlines;

	RegionCoverage(RegionRepository regions) {
		this.regions = regions;
	}

	@EventListener
	void on(RegionsChanged event) {
		outlines = null;
	}

	@Override
	public boolean covers(Coordinate point) {
		List<Outline> known = outlines;
		if (known == null) {
			known = regions.findOutlines().stream().map(Outline::parse).toList();
			outlines = known;
		}
		return known.stream().anyMatch(outline -> outline.contains(point));
	}
}
