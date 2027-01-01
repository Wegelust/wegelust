/** Places closer to each other than this are shown as one, in pixels. About as wide as a marker with its number. */
const CLUSTER_RADIUS = 38;
/** From this zoom on every place has its own marker, otherwise nobody could ever reach a bakery in a supermarket. */
export const SEPARATE_ZOOM = 16;
const TILE_SIZE = 512;

/** While zooming the places are only combined again after each of these steps. They never come closer than the radius in between. */
export const clusterZoom = (zoom) => Math.min(Math.floor(zoom * 2) / 2, SEPARATE_ZOOM);

/** Position on the map of the world in pixels. */
function toPixels({ lon, lat }, zoom) {
	const size = TILE_SIZE * 2 ** zoom;
	const sine = Math.sin((lat * Math.PI) / 180);
	return { x: ((lon + 180) / 360) * size, y: (0.5 - Math.log((1 + sine) / (1 - sine)) / (4 * Math.PI)) * size };
}

/**
 * Combines places that would cover each other. Each cluster has a `place`, where it is shown, and its `members` including that
 * one. Places that are `isFixed` always stand for themselves and take in those around them. Only places with the same
 * result of `kindOf` are combined.
 */
export function clusterPlaces(places, zoom, { isFixed, kindOf }) {
	const located = places.map((place) => ({ place, kind: kindOf(place), fixed: isFixed(place), ...toPixels(place, zoom) }));
	const clusters = [];
	const nearest = ({ kind, x, y }) => {
		let best = null;
		let closest = zoom < SEPARATE_ZOOM ? CLUSTER_RADIUS : 0;
		for (const cluster of clusters) {
			const away = cluster.kind === kind ? Math.hypot(cluster.x - x, cluster.y - y) : Infinity;
			if (away < closest) {
				best = cluster;
				closest = away;
			}
		}
		return best;
	};
	const others = [];
	for (const candidate of [...located.filter(({ fixed }) => fixed), ...located.filter(({ fixed }) => !fixed)]) {
		if (candidate.fixed || !nearest(candidate)) {
			clusters.push({ ...candidate, members: [candidate.place] });
		} else {
			others.push(candidate);
		}
	}
	// only now all clusters are known, and with them the closest one
	others.forEach((candidate) => nearest(candidate).members.push(candidate.place));
	return clusters.map(({ place, members, fixed }) => ({ place, members, fixed }));
}
