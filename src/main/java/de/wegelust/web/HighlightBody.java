package de.wegelust.web;

import de.wegelust.highlight.Highlight;
import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The scripts show highlights together with places, which have a type.
 *
 * @param poiType  what it is besides a highlight, null if that is not known
 * @param archived whether it does not exist any longer
 * @param pictures their ids
 * @param fromOthers whether somebody else has shared it
 * @param creator  who that was, null if the account has been deleted
 */
record HighlightBody(String id, String type, String name, @Nullable String description, @Nullable PoiType poiType, double lon, double lat,
					 boolean archived, List<Long> pictures, boolean fromOthers, @Nullable String creator) {

	static List<HighlightBody> of(List<Highlight> highlights) {
		return highlights.stream().map(HighlightBody::of).toList();
	}

	static HighlightBody of(Highlight highlight) {
		return new HighlightBody(highlight.id(), "HIGHLIGHT", highlight.name(),
			highlight.description(), highlight.poiType(), highlight.lon(), highlight.lat(), highlight.archived(), highlight.pictures(),
			highlight.fromOthers(), highlight.creator());
	}
}
