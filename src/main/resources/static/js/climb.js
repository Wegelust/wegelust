const STEP = 25;
/** Shorter ramps can not be told apart from errors in the elevation data. */
const WINDOW = 200;
/** The climb goes on as long as it stays about as steep as its steepest part. */
const STILL_STEEP = 0.7;

/** Elevations in even steps, averaged over 100 m to remove jumps in the data. */
function sample(coordinates, distances) {
	const elevations = [];
	let next = 1;
	for (let meters = 0; meters <= distances.at(-1); meters += STEP) {
		while (distances[next] < meters) {
			next++;
		}
		const length = distances[next] - distances[next - 1];
		const share = length === 0 ? 0 : (meters - distances[next - 1]) / length;
		const from = coordinates[next - 1][2];
		elevations.push(from + share * (coordinates[next][2] - from));
	}
	return elevations.map((_, index) => {
		const near = elevations.slice(Math.max(index - 2, 0), index + 3);
		return near.reduce((a, b) => a + b) / near.length;
	});
}

/**
 * The steepest climb of at least 200 m, with its average gradient (0.1 is 10 %) and length in meters.
 * Null if the route is shorter than that or has no elevation.
 */
export function steepestClimb(coordinates, distances) {
	if (coordinates.length < 2 || distances.at(-1) < WINDOW || coordinates.some((coordinate) => coordinate.length < 3)) {
		return null;
	}
	const elevations = sample(coordinates, distances);
	const gradient = (from, to) => (elevations[to] - elevations[from]) / ((to - from) * STEP);

	const size = WINDOW / STEP;
	let from = 0;
	for (let i = 1; i + size < elevations.length; i++) {
		if (gradient(i, i + size) > gradient(from, from + size)) {
			from = i;
		}
	}
	let to = from + size;
	const limit = gradient(from, to) * STILL_STEEP;
	if (limit > 0) {
		while (from >= 2 && gradient(from - 2, from) >= limit) {
			from -= 2;
		}
		while (to + 2 < elevations.length && gradient(to, to + 2) >= limit) {
			to += 2;
		}
	}
	return { gradient: gradient(from, to), length: (to - from) * STEP };
}
