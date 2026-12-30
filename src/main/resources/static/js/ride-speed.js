import { distance } from "./line.js";

/** The same rules as in RideTimes, so that a ride has the same average speed after it has been imported. */
const STANDING_RADIUS = 15;
/** In seconds, anything shorter could also be slow riding. */
const MIN_STOP = 15;
const WALKING_SPEED = 1;

/**
 * The `line` of a GPX file with its length in `meters`. The `points` have their time in seconds, those whose time is unknown
 * or goes back are missing.
 */
export function readTrack(gpx) {
	const line = [];
	const points = [];
	let meters = 0;
	let previous = null;
	for (const part of gpx.split(/<trkpt\b/).slice(1)) {
		const position = [Number(part.match(/\blon="([^"]+)"/)?.[1]), Number(part.match(/\blat="([^"]+)"/)?.[1])];
		meters += previous ? distance(previous, position) : 0;
		previous = position;
		line.push(position);
		const seconds = Date.parse(part.match(/<time>([^<]+)</)?.[1]) / 1000;
		if (seconds > (points.at(-1)?.seconds ?? -Infinity)) {
			points.push({ position, meters, seconds });
		}
	}
	return { line, points, meters };
}

/** Index of the last point of the stop that begins at the given one, or the same index if there is none. */
function endOfStop(points, start) {
	const first = points[start];
	let end = start;
	while (end + 1 < points.length && distance(first.position, points[end + 1].position) <= STANDING_RADIUS) {
		end++;
	}
	if (end > start && points[end].seconds - first.seconds >= MIN_STOP) {
		return end;
	}
	// the device paused by itself and continued a bit further away
	const next = points[start + 1];
	const gap = next.seconds - first.seconds;
	return gap >= MIN_STOP && distance(first.position, next.position) / gap < WALKING_SPEED ? start + 1 : start;
}

/** In km/h without the stops, null if the times do not tell. */
export function averageSpeed({ points, meters }) {
	if (points.length < 2) {
		return null;
	}
	let moving = points.at(-1).seconds - points[0].seconds;
	for (let i = 0; i < points.length - 1;) {
		const end = endOfStop(points, i);
		moving -= points[end].seconds - points[i].seconds;
		i = Math.max(end, i + 1);
	}
	return moving > 0 ? meters / moving * 3.6 : null;
}
