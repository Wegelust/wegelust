const EARTH_RADIUS = 6371008.8;
const radians = (degrees) => (degrees * Math.PI) / 180;

function distance([lon1, lat1], [lon2, lat2]) {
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
	return low > 0 && meters - distances[low - 1] < distances[low] - meters ? low - 1 : low;
}
