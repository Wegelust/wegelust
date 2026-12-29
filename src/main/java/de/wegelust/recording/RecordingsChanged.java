package de.wegelust.recording;

/** Published after recordings of a user have been added or removed, or their bike has changed. */
public record RecordingsChanged(long userId) {
}
