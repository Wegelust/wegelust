package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Tile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/** Finds places in the own database. */
@Component
class PlaceSearch implements PoiProvider {

	private final PlaceRepository places;

	PlaceSearch(PlaceRepository places) {
		this.places = places;
	}

	@Override
	public List<Place> findNear(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters) {
		return places.find(Tile.near(line, maxDistanceMeters), categories);
	}
}
