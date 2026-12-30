package de.wegelust.recording;

/**
 * Published after recordings of a user have been added or removed, or their bike has changed.
 *
 * @param lines false if only the bike has changed
 */
public record RecordingsChanged(long userId, boolean lines) {

	public RecordingsChanged(long userId) {
		this(userId, true);
	}
}
