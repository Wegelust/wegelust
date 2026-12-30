import { distance, indexAt, project } from "./line.js";

/** Whether a route with this mode ends where it has started. */
export const returnsToStart = (mode) => mode === "ROUND_TRIP";

/** Index of a new waypoint at this distance on the route, between the two that are before and after it. */
export function insertionIndex({ waypoints, mode }, { waypointDistances }, distanceFromStart) {
	const next = waypointDistances.findIndex((distance) => distance > distanceFromStart);
	const end = returnsToStart(mode) ? waypoints.length : waypoints.length - 1;
	return next === -1 ? end : Math.max(next, 1);
}

/**
 * Index of a new waypoint between the two others where it makes the way the least longer.
 * `route` is null while there is none, otherwise it needs the distances of its coordinates.
 */
export function cheapestIndex({ waypoints, mode }, route, position) {
	const places = waypoints.map(({ lon, lat }) => [lon, lat]);
	if (returnsToStart(mode) && places.length > 1) {
		places.push(places[0]);
	}
	const ends = route?.waypointDistances.map((meters) => indexAt(route.distances, meters));
	/** There and back from the route, because it may be far away from the straight line between the waypoints. */
	const detourFromRoute = (index) => {
		const [from, to] = [ends[index - 1], ends[index] + 1];
		return 2 * project(position, { coordinates: route.coordinates.slice(from, to), distances: route.distances.slice(from, to) }).distance;
	};
	let best = waypoints.length;
	let shortest = Infinity;
	// Backwards, so that of the way there and the way back it is the latter. A round trip grows in the order of the clicks.
	for (let index = places.length - 1; index > 0; index--) {
		const [before, after] = [places[index - 1], places[index]];
		const straight = distance(before, position) + distance(position, after) - distance(before, after);
		const detour = route ? Math.min(straight, detourFromRoute(index)) : straight;
		// a meter is only a rounding error
		if (detour < shortest - 1) {
			shortest = detour;
			best = index;
		}
	}
	return best;
}

/** The waypoint with those before and after it. */
export function stopsAround({ waypoints, mode }, index) {
	const roundTrip = returnsToStart(mode);
	const before = waypoints[index - 1] ?? (roundTrip ? waypoints.at(-1) : null);
	const after = waypoints[index + 1] ?? (roundTrip ? waypoints[0] : null);
	return [before, waypoints[index], after].filter(Boolean);
}
