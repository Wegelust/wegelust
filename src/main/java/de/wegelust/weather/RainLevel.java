package de.wegelust.weather;

/** In mm per hour, from which on there is a level. */
public final class RainLevel {

	public static final double LIGHT = 0.1;
	/** A rain jacket is necessary. */
	public static final double JACKET = 1;
	public static final double HEAVY = 10;

	private RainLevel() {
	}
}
