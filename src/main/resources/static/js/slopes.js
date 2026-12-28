import { part } from "./line.js";

/** A color blends into the next one over this length on each side of their border, whichever is longer. */
const BLEND = { pixels: 12, meters: 100 };
/** Pixels of a blend that have the same color. */
const STEP = 2;
const MAX_STEPS = 24;

/**
 * Divides the route into parts with the level of their slope. Between two slopes it changes in small steps, so that
 * their colors blend. The middle of each slope always has its own level, no matter how short it is.
 */
export function blendSlopes(route, metersPerPixel) {
	const { slopes, distances } = route;
	const total = distances.at(-1);
	const longest = Math.max(BLEND.pixels * metersPerPixel, BLEND.meters);
	const blend = ({ fromMeters, toMeters }) => Math.min(longest, (toMeters - fromMeters) / 2);
	const parts = [];
	let end = 0;

	function add(to, slope) {
		if (to > end) {
			parts.push({ coordinates: part(route, end, to), slope });
			end = to;
		}
	}

	slopes.forEach((slope, index) => {
		const next = slopes[index + 1];
		if (!next) {
			// the slopes are measured in steps, so the last one may end a little too early
			add(total, slope.level);
			return;
		}
		const from = slope.toMeters - blend(slope);
		const length = blend(slope) + blend(next);
		const steps = Math.min(Math.max(Math.ceil(length / metersPerPixel / STEP), 2), MAX_STEPS);
		add(from, slope.level);
		for (let i = 0; i < steps; i++) {
			add(from + (length * (i + 1)) / steps, slope.level + ((next.level - slope.level) * (i + 0.5)) / steps);
		}
	});
	return parts;
}
