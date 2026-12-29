package de.wegelust.settings;

import jakarta.validation.constraints.NotNull;

/**
 * How the map reacts to the user.
 *
 * @param scrolling what the mouse wheel does to the map, and two fingers on a trackpad
 */
public record MapSettings(@NotNull Scrolling scrolling) {

	public static final MapSettings DEFAULTS = new MapSettings(Scrolling.ZOOM);

	public enum Scrolling {
		ZOOM, MOVE
	}
}
