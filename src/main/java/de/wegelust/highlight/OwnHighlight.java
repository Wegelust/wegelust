package de.wegelust.highlight;

import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A highlight with everything its owner needs to keep it up to date.
 *
 * @param poi     the place of OpenStreetMap it is linked to, null if there is none
 * @param problem what the user should check, null if there is nothing
 * @param tours   how many planned tours contain it
 * @param pictures their ids
 * @param shared  whether all users see it
 * @param reports what others have noticed and the owner has not checked yet
 * @param answeredReports those the owner has checked, but no admin
 */
public record OwnHighlight(long id, String name, @Nullable String description, @Nullable PoiType poiType, double lon, double lat,
						   @Nullable LinkedPoi poi, @Nullable Problem problem, boolean archived, int tours,
						   List<Long> pictures, boolean shared, List<String> reports, List<String> answeredReports) {

	/** The place as it was when it was linked or checked. */
	public record LinkedPoi(String id, @Nullable String name, double lon, double lat) {
	}

	public enum Problem {
		/** OpenStreetMap does not contain it any longer. It may also have been drawn anew, with another id. */
		MISSING,
		/** OpenStreetMap says that it is out of use. */
		CLOSED,
		MOVED, RENAMED
	}
}
