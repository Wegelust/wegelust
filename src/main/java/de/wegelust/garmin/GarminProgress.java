package de.wegelust.garmin;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * How far the rides of a user have been fetched.
 *
 * @param total       how many rides are new, 0 as long as that is not known
 * @param done        how many of them are finished
 * @param secondsLeft an estimate, null if it is not known
 * @param failed      the names of rides that could not be read
 * @param problem     why it has ended early, null if it has not
 * @param keyRejected whether the user needs a new API key
 */
public record GarminProgress(State state, int total, int done, @Nullable Long secondsLeft, int imported, int replaced, int duplicates,
							 List<String> failed, @Nullable String problem, boolean keyRejected) {

	public enum State {
		COUNTING, LOADING, DONE, STOPPED, FAILED;

		public boolean isRunning() {
			return this == COUNTING || this == LOADING;
		}
	}
}
