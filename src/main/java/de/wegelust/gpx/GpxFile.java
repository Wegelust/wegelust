package de.wegelust.gpx;

import de.wegelust.track.Track;
import de.wegelust.track.TrackPlace;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * @param places   waypoints of the file, they belong to all of its tracks. Those of Komoot are left out.
 * @param komootId of the tour at Komoot, null if the file does not come from there
 */
public record GpxFile(List<Track> tracks, List<TrackPlace> places, @Nullable String komootId) {

	/** What komootgpx adds to the names of recorded tours. Planned ones have times as well, so those do not tell. */
	private static final String RIDDEN = " (Completed)";

	/** Whether the track has been ridden, as far as the file tells. */
	public boolean isRidden(Track track) {
		return komootId == null ? track.startedAt() != null : track.name() != null && track.name().endsWith(RIDDEN);
	}

	/** The name in the file, without what has been added to it. */
	public @Nullable String nameOf(Track track) {
		String name = track.name();
		return komootId != null && name != null && name.endsWith(RIDDEN) ? name.substring(0, name.length() - RIDDEN.length()) : name;
	}
}
