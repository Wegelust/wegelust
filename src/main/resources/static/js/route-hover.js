/** How far from the route the pointer may be, in pixels. */
const REACH = 8;
/** Places on the route closer to each other than this cannot be told apart, in pixels. */
const SAME_PLACE = 1;

/**
 * The place on the line closest to the point, or null if none is within reach. Where the line uses a road more than
 * once, it is the one closest to the previous distance from the start.
 */
export function nearestPlace(map, { coordinates, distances }, point, maxDistance, previous = 0) {
	// projecting only what is close is much faster for long routes
	const corners = [[-1, -1], [1, -1], [1, 1], [-1, 1]]
		.map(([x, y]) => map.unproject([point.x + x * maxDistance, point.y + y * maxDistance]));
	const [lons, lats] = [corners.map(({ lng }) => lng), corners.map(({ lat }) => lat)];
	const [west, south, east, north] = [Math.min(...lons), Math.min(...lats), Math.max(...lons), Math.max(...lats)];
	const places = [];
	for (let i = 1; i < coordinates.length; i++) {
		const [[lon1, lat1], [lon2, lat2]] = [coordinates[i - 1], coordinates[i]];
		if (Math.max(lon1, lon2) < west || Math.min(lon1, lon2) > east || Math.max(lat1, lat2) < south || Math.min(lat1, lat2) > north) {
			continue;
		}
		const [a, b] = [map.project([lon1, lat1]), map.project([lon2, lat2])];
		const [dx, dy] = [b.x - a.x, b.y - a.y];
		const along = ((point.x - a.x) * dx + (point.y - a.y) * dy) / (dx * dx + dy * dy || 1);
		const t = Math.min(Math.max(along, 0), 1);
		const [x, y] = [a.x + t * dx, a.y + t * dy];
		const distance = Math.hypot(x - point.x, y - point.y);
		if (distance < maxDistance) {
			places.push({
				x, y, distance,
				lngLat: [lon1 + t * (lon2 - lon1), lat1 + t * (lat2 - lat1)],
				distanceFromStart: distances[i - 1] + t * (distances[i] - distances[i - 1]),
			});
		}
	}
	if (places.length === 0) {
		return null;
	}
	const nearest = places.reduce((a, b) => (b.distance < a.distance ? b : a));
	const change = ({ distanceFromStart }) => Math.abs(distanceFromStart - previous);
	return places
		.filter(({ x, y }) => Math.hypot(x - nearest.x, y - nearest.y) < SAME_PLACE)
		.reduce((a, b) => (change(b) < change(a) ? b : a));
}

/**
 * Follows the pointer along the route. `hoveredRoute` returns the route, or null if there is nothing to follow.
 * `onHover` receives the place on the route, or null when the pointer has left it or is over a picture, which can be clicked itself.
 */
export function createRouteHover(routeMap, hoveredRoute, onHover) {
	const { map } = routeMap;
	let current = null;

	function leave() {
		if (current) {
			current = null;
			onHover(null);
		}
	}

	map.on("mousemove", ({ point, originalEvent }) => {
		const route = hoveredRoute();
		const place = route && !originalEvent.buttons && !map.isMoving() && !originalEvent.target.closest(".marker--picture")
			? nearestPlace(map, route, point, REACH, current?.distanceFromStart)
			: null;
		if (place) {
			current = place;
			onHover(place);
		} else {
			leave();
		}
	});
	map.on("movestart", leave);
	map.getCanvasContainer().addEventListener("mouseleave", leave);
}
