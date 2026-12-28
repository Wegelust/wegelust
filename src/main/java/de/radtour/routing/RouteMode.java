package de.radtour.routing;

public enum RouteMode {
	A_TO_B,
	/** Leads back to the first waypoint. */
	ROUND_TRIP,
	/** Comes from a GPX file. Has no waypoints and is never recalculated. */
	IMPORTED
}
