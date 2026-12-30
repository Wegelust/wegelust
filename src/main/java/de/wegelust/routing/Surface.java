package de.wegelust.routing;

import org.jspecify.annotations.Nullable;

/** What a way is made of. OpenStreetMap knows many more, similar ones to ride on are the same here. */
public enum Surface {

	ASPHALT, PAVING_STONES, COBBLESTONE, FINE_GRAVEL, COARSE_GRAVEL, SOIL, GRASS, SAND,
	/** Nobody has entered it yet. */
	UNKNOWN;

	/** @param tag value of the tag "surface", null if there is none */
	public static Surface of(@Nullable String tag) {
		return switch (tag) {
			// wood and metal are bridges, and most ways that are only known to be paved have asphalt
			case "asphalt", "paved", "concrete", "wood", "metal" -> ASPHALT;
			case "paving_stones", "grass_paver" -> PAVING_STONES;
			case "sett", "cobblestone" -> COBBLESTONE;
			case "compacted", "fine_gravel" -> FINE_GRAVEL;
			case "gravel", "pebblestone", "rock", "stone", "unpaved" -> COARSE_GRAVEL;
			case "ground", "dirt", "earth", "mud", "clay", "laterite" -> SOIL;
			case "grass" -> GRASS;
			case "sand" -> SAND;
			case null, default -> UNKNOWN;
		};
	}

	public boolean isPaved() {
		return this == ASPHALT || this == PAVING_STONES || this == COBBLESTONE;
	}
}
