import { SEARCH_COLORS } from "./colors.js";

const EARTH_RADIUS = 6_371_000;
/** Milliseconds a round trip takes to be drawn and to disappear afterwards, and between the first ones. */
const DRAW = 2600;
const FADE = 700;
const DELAY = 550;
/** Turns each round trip far away from the previous ones, so that they spread in all directions. */
const GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));
/** Points on the circle a round trip is made from, and how often the lines between them are bent like roads. */
const CORNERS = 9;
const BENDS = 4;
/** How much longer a round trip is than its circle, because of the bends. */
const DETOUR = 1.25;
/** Length of the bright end of a line, as a part of the whole. */
const TAIL = 0.22;

const radius = (distanceMeters) => distanceMeters / (2 * Math.PI * DETOUR);
const between = (low, high) => low + Math.random() * (high - low);

function toCoordinate({ lon, lat }, [east, north]) {
	const degrees = 180 / Math.PI / EARTH_RADIUS;
	return [lon + east * degrees / Math.cos(lat * Math.PI / 180), lat + north * degrees];
}

/** Moves the middle of each section to the side, which makes the line look like a road. */
function bend(points) {
	return points.flatMap(([x, y], index) => {
		if (index === 0) {
			return [[x, y]];
		}
		const [fromX, fromY] = points[index - 1];
		const shift = between(-0.2, 0.2);
		return [[(fromX + x) / 2 - (y - fromY) * shift, (fromY + y) / 2 + (x - fromX) * shift], [x, y]];
	});
}

/** An invented round trip that leaves the start in the direction of the bearing. */
function randomLoop(start, bearing, distanceMeters) {
	const size = radius(distanceMeters) * between(0.75, 1);
	const turn = Math.random() < 0.5 ? 1 : -1;
	let points = Array.from({ length: CORNERS + 1 }, (_, index) => {
		if (index === 0 || index === CORNERS) {
			return [0, 0];
		}
		const angle = bearing + Math.PI + turn * 2 * Math.PI * index / CORNERS;
		const distance = size * between(0.75, 1.1);
		return [size * Math.sin(bearing) + distance * Math.sin(angle), size * Math.cos(bearing) + distance * Math.cos(angle)];
	});
	for (let i = 0; i < BENDS; i++) {
		points = bend(points);
	}
	return points.map((point) => toCoordinate(start, point));
}

/** An invented way between two places. */
function randomWay(from, to) {
	const metersPerDegree = Math.PI / 180 * EARTH_RADIUS;
	const end = [(to.lon - from.lon) * metersPerDegree * Math.cos(from.lat * Math.PI / 180), (to.lat - from.lat) * metersPerDegree];
	const side = between(-0.35, 0.35);
	let points = Array.from({ length: CORNERS + 1 }, (_, index) => {
		const along = index / CORNERS;
		const away = Math.sin(Math.PI * along) * (side + between(-0.06, 0.06));
		return [end[0] * along - end[1] * away, end[1] * along + end[0] * away];
	});
	for (let i = 0; i < BENDS; i++) {
		points = bend(points);
	}
	return points.map((point) => toCoordinate(from, point));
}

/** The line up to the progress, brightest at its end. */
function gradient(color, progress, opacity) {
	const shade = (strength) => color + Math.round(strength * opacity * 255).toString(16).padStart(2, "0");
	const end = Math.min(Math.max(progress, 0.002), 0.998);
	return ["interpolate", ["linear"], ["line-progress"],
		0, shade(0.45), ...(end > TAIL ? [end - TAIL, shade(0.45)] : []), end, shade(1), end + 0.001, shade(progress < 1 ? 0 : 1)];
}

/**
 * Pretends to calculate round trips or ways on the map while the server does it, and lets the edge of the window glow.
 * The lines are random, the server only tells the result.
 */
export function createSearchAnimation(routeMap) {
	const glow = document.createElement("div");
	glow.className = "search-glow";
	glow.hidden = true;
	// inside of the map, because it is in front of the scale and the copyright, but behind all other elements
	routeMap.map.getContainer().append(glow);
	let frame = null;

	function stop() {
		// the lines may belong to another animation
		if (glow.hidden) {
			return;
		}
		cancelAnimationFrame(frame);
		frame = null;
		glow.hidden = true;
		SEARCH_COLORS.forEach((_, index) => routeMap.setSearchLine(index, []));
	}

	/** `createLine` receives a bearing that is different for each line. */
	function start(createLine) {
		stop();
		glow.hidden = false;
		if (matchMedia("(prefers-reduced-motion: reduce)").matches) {
			return;
		}
		const startedAt = performance.now();
		let bearing = between(0, 2 * Math.PI);
		const rounds = SEARCH_COLORS.map(() => -1);

		function draw(now) {
			frame = requestAnimationFrame(draw);
			SEARCH_COLORS.forEach((color, index) => {
				const elapsed = now - startedAt - index * DELAY;
				if (elapsed < 0) {
					return;
				}
				const round = Math.floor(elapsed / (DRAW + FADE));
				if (round !== rounds[index]) {
					rounds[index] = round;
					bearing += GOLDEN_ANGLE;
					routeMap.setSearchLine(index, createLine(bearing));
				}
				const time = elapsed % (DRAW + FADE);
				const progress = Math.min(time / DRAW, 1);
				const opacity = 1 - Math.max(time - DRAW, 0) / FADE;
				routeMap.setSearchGradient(index, gradient(color, 1 - (1 - progress) ** 1.6, opacity));
			});
		}

		frame = requestAnimationFrame(draw);
	}

	return {
		/** With a destination it pretends to look for ways to it, otherwise for round trips of this length. */
		start(from, distanceMeters, to = null) {
			start((bearing) => (to ? randomWay(from, to) : randomLoop(from, bearing, distanceMeters)));
		},
		/** Pretends to look for ways of these legs, each with the places `from` and `to`. Without any only the edge glows. */
		startLegs(legs) {
			let next = 0;
			start(() => {
				if (legs.length === 0) {
					return [];
				}
				const { from, to } = legs[next++ % legs.length];
				return randomWay(from, to);
			});
		},
		stop,
		/** Corners of the area the lines may reach. */
		area(from, distanceMeters) {
			const reach = 2 * radius(distanceMeters);
			return [[-reach, -reach], [reach, reach]].map((corner) => toCoordinate(from, corner));
		},
	};
}
