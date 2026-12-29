package de.wegelust.routing;

public enum RouteMode {
	A_TO_B,
	/** From the first to the last waypoint like {@link #A_TO_B}, with nights in between. */
	MULTI_DAY,
	/** Leads back to the first waypoint. */
	ROUND_TRIP,
	/** Comes from a GPX file. Has no waypoints and is never recalculated. */
	IMPORTED
}
