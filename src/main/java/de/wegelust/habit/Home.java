package de.wegelust.habit;

import org.jspecify.annotations.Nullable;

/**
 * Where a user lives.
 *
 * @param place       null if it is unknown
 * @param moved       where most rides start now, if that is far away from what the user has entered. They have to confirm it.
 * @param recognized  whether the rides tell a home, also if it is not used
 */
public record Home(Source source, @Nullable FrequentPlace place, @Nullable FrequentPlace moved, boolean recognized) {

	public enum Source {
		/** From the rides. */
		RECOGNIZED,
		/** By the user, that always counts more. */
		ENTERED,
		UNKNOWN
	}
}
