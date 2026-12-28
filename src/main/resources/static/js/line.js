const EARTH_RADIUS = 6371008.8;
const radians = (degrees) => (degrees * Math.PI) / 180;

/** Meters between two coordinates. */
export function distance([lon1, lat1], [lon2, lat2]) {
	const h =
		Math.sin(radians(lat2 - lat1) / 2) ** 2 +
		Math.cos(radians(lat1)) * Math.cos(radians(lat2)) * Math.sin(radians(lon2 - lon1) / 2) ** 2;
	return 2 * EARTH_RADIUS * Math.asin(Math.sqrt(h));
}

/** Distance from the start in meters for every coordinate. */
export function cumulativeDistances(coordinates) {
	const distances = [0];
	for (let i = 1; i < coordinates.length; i++) {
		distances.push(distances[i - 1] + distance(coordinates[i - 1], coordinates[i]));
	}
	return distances;
}

/** Index of the coordinate closest to the given distance from the start. */
export function indexAt(distances, meters) {
	const index = firstFrom(distances, meters);
	return index > 0 && meters - distances[index - 1] < distances[index] - meters ? index - 1 : index;
}

/** Index of the first coordinate that is at least the given distance from the start. */
function firstFrom(distances, meters) {
	let low = 0;
	let high = distances.length - 1;
	while (low < high) {
		const middle = (low + high) >> 1;
		if (distances[middle] < meters) {
			low = middle + 1;
		} else {
			high = middle;
		}
	}
	return low;
}

/** The part of the line between two distances from the start. Both ends may be between coordinates. */
export function part({ coordinates, distances }, from, to) {
	const at = (next, meters) => {
		if (next === 0 || distances[next] <= meters) {
			return coordinates[next];
		}
		const share = (meters - distances[next - 1]) / (distances[next] - distances[next - 1]);
		return coordinates[next - 1].map((value, axis) => value + share * (coordinates[next][axis] - value));
	};
	const start = firstFrom(distances, from);
	const end = firstFrom(distances, to);
	return [at(start, from), ...coordinates.slice(start, end), at(end, to)];
}

/** The place on the line closest to the coordinate: how far away it is, and how far from the start. */
export function project([lon, lat], { coordinates, distances }) {
	// close enough to a plane for what is near the line
	const scale = Math.cos(radians(lat));
	const toPlane = (coordinate) => [radians(coordinate[0] - lon) * scale * EARTH_RADIUS, radians(coordinate[1] - lat) * EARTH_RADIUS];
	let nearest = { distance: Infinity, distanceFromStart: 0 };
	let b = toPlane(coordinates[0]);
	for (let i = 1; i < coordinates.length; i++) {
		const a = b;
		b = toPlane(coordinates[i]);
		const [dx, dy] = [b[0] - a[0], b[1] - a[1]];
		const t = Math.min(Math.max(-(a[0] * dx + a[1] * dy) / (dx * dx + dy * dy || 1), 0), 1);
		const away = Math.hypot(a[0] + t * dx, a[1] + t * dy);
		if (away < nearest.distance) {
			nearest = { distance: away, distanceFromStart: distances[i - 1] + t * (distances[i] - distances[i - 1]) };
		}
	}
	return nearest;
}
