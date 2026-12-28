package de.radtour.poi;

import de.radtour.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;

/** Finds places near a line. */
public interface PoiProvider {

	List<Place> findNear(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters);

	/**
	 * @param website an address that starts with http:// or https://
	 * @param area whether the position is only the center of a larger area
	 */
	record Place(String id, PoiType type, @Nullable String name, @Nullable String openingHours,
				 @Nullable String website, Coordinate position, boolean area) {
	}
}
