package de.wegelust.region;

import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;

/**
 * An extract of Geofabrik with the places of an area.
 *
 * @param error      why the last import has failed, for the user
 * @param importedAt null as long as there are no places
 * @param dataFrom   when the extract was made
 */
public record Region(String id, String name, State state, @Nullable String error, OffsetDateTime requestedAt,
					 @Nullable OffsetDateTime importedAt, @Nullable OffsetDateTime dataFrom, @Nullable Integer placeCount) {

	/** Of the last import. The places of an earlier one stay until it is complete. */
	public enum State {
		WAITING, RUNNING, DONE, FAILED
	}
}
