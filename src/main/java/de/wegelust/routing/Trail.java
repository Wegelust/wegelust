package de.wegelust.routing;

import org.jspecify.annotations.Nullable;

/** How difficult a trail is for mountain bikes, as entered in OpenStreetMap with the tag "mtb:scale". */
public enum Trail {

	S0, S1, S2, S3, S4, S5, S6,
	/** A path, but nobody has entered yet how difficult it is. */
	UNKNOWN;

	/**
	 * @param scale value of the tag "mtb:scale", null if there is none. A plus or minus does not change the level.
	 * @param path  whether the way is an unpaved path
	 * @return null if the way is no trail, UNKNOWN for other values
	 */
	public static @Nullable Trail of(@Nullable String scale, boolean path) {
		if (scale != null && scale.matches("[0-6][+-]?")) {
			return values()[scale.charAt(0) - '0'];
		}
		return path || scale != null ? UNKNOWN : null;
	}
}
