package de.wegelust.region;

import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiCoverage;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/** The areas of all regions that have been imported. */
@Component
class RegionCoverage implements PoiCoverage {

	private final RegionRepository regions;
	private @Nullable List<Outline> outlines;

	RegionCoverage(RegionRepository regions) {
		this.regions = regions;
	}

	/** Before others that react to the change ask for the new areas. */
	@EventListener
	@Order(Ordered.HIGHEST_PRECEDENCE)
	synchronized void on(RegionsChanged event) {
		outlines = null;
	}

	@Override
	public boolean covers(Coordinate point) {
		return outlines().stream().anyMatch(outline -> outline.contains(point));
	}

	/** A change waits until they are loaded, otherwise the outdated ones would be kept. */
	private synchronized List<Outline> outlines() {
		if (outlines == null) {
			outlines = regions.findOutlines().stream().map(Outline::parse).toList();
		}
		return outlines;
	}
}
