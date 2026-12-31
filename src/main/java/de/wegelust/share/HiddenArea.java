package de.wegelust.share;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;

/**
 * A circle around a start or a destination that nobody may find, for example a home. Whoever has seen enough lines that end at
 * it knows the whole circle. That is why its center is moved by a random distance, the place may be anywhere around it.
 */
record HiddenArea(Coordinate center) {

	static final double RADIUS_METERS = 1200;
	/** How far the center of a new area is away from the place at most. */
	static final double MAX_SHIFT_METERS = 500;
	/** At least that much is between a place and the edge of its area. */
	static final double MIN_HIDDEN_METERS = 500;

	boolean contains(Coordinate place) {
		return Geo.distance(center, place) < RADIUS_METERS;
	}

	/** Whether the place is far enough from the edge. Rides from the same door begin some meters apart, they need the same area. */
	boolean hides(Coordinate place) {
		return Geo.distance(center, place) <= RADIUS_METERS - MIN_HIDDEN_METERS;
	}
}
