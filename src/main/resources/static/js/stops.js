/** Whether a route with this mode ends where it has started. */
export const returnsToStart = (mode) => mode === "ROUND_TRIP";

/** Index of a new waypoint at this distance on the route, between the two that are before and after it. */
export function insertionIndex({ waypoints, mode }, { waypointDistances }, distanceFromStart) {
	const next = waypointDistances.findIndex((distance) => distance > distanceFromStart);
	const end = returnsToStart(mode) ? waypoints.length : waypoints.length - 1;
	return next === -1 ? end : Math.max(next, 1);
}

/** The waypoint with those before and after it. */
export function stopsAround({ waypoints, mode }, index) {
	const roundTrip = returnsToStart(mode);
	const before = waypoints[index - 1] ?? (roundTrip ? waypoints.at(-1) : null);
	const after = waypoints[index + 1] ?? (roundTrip ? waypoints[0] : null);
	return [before, waypoints[index], after].filter(Boolean);
}
