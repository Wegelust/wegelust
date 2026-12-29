package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;

/** Finds places near a line. Some of them may be farther away. */
public interface PoiProvider {

	List<Place> findNear(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters);

	/** Requests the places near all these lines at once, so that they are found without another request afterwards. */
	default void prepare(List<List<Coordinate>> lines, Set<PoiType.Category> categories, int maxDistanceMeters) {
	}

	/**
	 * @param website an address that starts with http:// or https://
	 * @param radius of the area around the position that belongs to the place in meters, 0 if it is only a point
	 */
	record Place(String id, PoiType type, @Nullable String name, @Nullable String openingHours,
				 @Nullable String website, Coordinate position, double radius) {
	}
}
