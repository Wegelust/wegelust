/** Index of a new waypoint at this distance on the route, between the two that are before and after it. */
export function insertionIndex({ waypoints, mode }, { waypointDistances }, distanceFromStart) {
	const next = waypointDistances.findIndex((distance) => distance > distanceFromStart);
	const end = mode === "A_TO_B" ? waypoints.length - 1 : waypoints.length;
	return next === -1 ? end : Math.max(next, 1);
}

/** The waypoint with those before and after it. */
export function stopsAround({ waypoints, mode }, index) {
	const roundTrip = mode === "ROUND_TRIP";
	const before = waypoints[index - 1] ?? (roundTrip ? waypoints.at(-1) : null);
	const after = waypoints[index + 1] ?? (roundTrip ? waypoints[0] : null);
	return [before, waypoints[index], after].filter(Boolean);
}
