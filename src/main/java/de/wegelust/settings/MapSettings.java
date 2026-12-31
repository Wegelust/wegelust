package de.wegelust.settings;

import jakarta.validation.constraints.NotNull;

/**
 * How the map looks and reacts to the user.
 *
 * @param scrolling what the mouse wheel does to the map, and two fingers on a trackpad
 * @param mapStyle  whether ways for bikes stand out on the map. It does not matter for satellite images.
 */
public record MapSettings(@NotNull Scrolling scrolling, @NotNull MapStyle mapStyle) {

	public static final MapSettings DEFAULTS = new MapSettings(Scrolling.ZOOM, MapStyle.CYCLING);

	public enum Scrolling {
		ZOOM, MOVE
	}

	public enum MapStyle {
		CYCLING, CLASSIC
	}
}
