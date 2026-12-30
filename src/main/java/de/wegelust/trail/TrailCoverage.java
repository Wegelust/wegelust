package de.wegelust.trail;

import de.wegelust.geo.Coordinate;

/** Knows for which areas there are trails at all. Elsewhere nothing found does not mean that there is nothing. */
public interface TrailCoverage {

	State at(Coordinate point);

	enum State {
		KNOWN,
		/** Not known yet, but an import is running or about to start. */
		IMPORTING,
		MISSING
	}
}
