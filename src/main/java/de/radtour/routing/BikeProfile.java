package de.radtour.routing;

public enum BikeProfile {
	/** Paved ways, avoids roads with traffic. */
	ROAD_QUIET,
	/** Paved ways, prefers direct main roads. */
	ROAD_FAST,
	/** Prefers unpaved ways, even if that is longer and hillier. */
	GRAVEL_UNPAVED,
	/** Direct ways for a gravel bike, paved or not. */
	GRAVEL_FAST
}
