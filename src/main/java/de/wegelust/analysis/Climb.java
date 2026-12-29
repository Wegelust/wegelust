package de.wegelust.analysis;

/**
 * A part of a route that goes up.
 *
 * @param fromMeters distance from the start of the route
 * @param toMeters   distance from the start of the route
 * @param gradient   average, 0.1 is 10 %
 */
public record Climb(double fromMeters, double toMeters, double gradient) {

	public double length() {
		return toMeters - fromMeters;
	}

	public double ascent() {
		return length() * gradient;
	}
}
