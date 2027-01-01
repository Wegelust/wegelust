package de.wegelust.poi;

import de.wegelust.geo.Area;
import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;

/** Finds places near a line or in an area. */
public interface PoiProvider {

	/** Some of them may be farther away. */
	List<Place> findNear(List<Coordinate> line, Set<PoiType.Category> categories, int maxDistanceMeters);

	/** At most {@code limit} places, those that suit cyclists come first, then those closest to the center. */
	List<Place> findIn(Area area, Set<PoiType> types, Coordinate center, int limit);

	/**
	 * @param website an address that starts with http:// or https://
	 * @param bikeFriendly whether it is certified to suit cyclists, false if nothing is known about that
	 * @param tents whether it is a campsite that is known to have space for tents
	 * @param radius of the area around the position that belongs to the place in meters, 0 if it is only a point
	 */
	record Place(String id, PoiType type, @Nullable String name, @Nullable String openingHours,
				 @Nullable String website, boolean bikeFriendly, boolean tents, Coordinate position, double radius) implements PoiPreference.Preferable {
	}
}
