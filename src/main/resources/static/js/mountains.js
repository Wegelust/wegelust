/** The picture of the mountains, in its own units. The heights of the mountains are measured from their base upwards. */
export const SCENE = { width: 1440, top: 400, height: 440 };

const MAX_HEIGHT = 365;
/** Units per meter, so that small hills do not become high mountains. */
const MAX_SCALE = 1.2;
/** Of the last and the first mountain. */
const BACK_BASE = 770;
const FRONT_BASE = 822;
/** How high a mountain may be, from the back to the front. Otherwise it would hide the ones behind it. */
const HEIGHTS = [1, 0.85, 0.6, 0.42, 0.3];
/** Shorter rides are not drawn narrower than this part of the picture. */
const MIN_WIDTH = 0.35;
/** The colors to use for this many mountains. The front one is as dark as the ground. */
const COLORS = { 1: [5], 2: [1, 5], 3: [1, 3, 5], 4: [1, 2, 4, 5], 5: [1, 2, 3, 4, 5] };
/** Outside of the picture the heart is not visible. */
const EDGE = 85;
/** The heart can be seen if it is not further below the mountains in front of it. */
const RIDER_HEIGHT = 45;
const PLACES = 9;
/** Parts of a slope that is bent like a hill. */
const SLOPE = Array.from({ length: 12 }, (_, index) => (index + 1) / 12);

/** The height of a line with ascending x at a position. */
function heightAt(points, x) {
	let low = 0;
	let high = points.length - 1;
	while (high - low > 1) {
		const middle = (low + high) >> 1;
		if (points[middle][0] <= x) {
			low = middle;
		} else {
			high = middle;
		}
	}
	const [[fromX, fromY], [toX, toY]] = [points[low], points[high]];
	const part = toX === fromX ? 0 : Math.min(Math.max((x - fromX) / (toX - fromX), 0), 1);
	return fromY + (toY - fromY) * part;
}

/** Where the heart comes in and goes out, so that it is not hidden for long. Null if it would never be visible. */
function visibleRange(points, others) {
	const isVisible = (x) => others.every((other) => heightAt(points, x) - RIDER_HEIGHT < heightAt(other, x));
	const places = Array.from({ length: SCENE.width / 10 + 1 }, (_, index) => index * 10).filter(isVisible);
	if (places.length === 0) {
		return null;
	}
	return [places[0] === 0 ? -EDGE : places[0] - 30, places.at(-1) === SCENE.width ? SCENE.width + EDGE : places.at(-1) + 30];
}

/**
 * Places the mountains, which are ordered from the back to the front. Adds the `points` of the line, its `color` from 1
 * to 5, the `range` for the heart, `heightAt` a position, and `pointAt` a distance from the start of the ride.
 */
export function layOutMountains(mountains) {
	const count = mountains.length;
	const longest = Math.max(...mountains.map(({ distanceMeters }) => distanceMeters));
	const lowest = Math.min(...mountains.flatMap(({ heights }) => heights));
	const highest = Math.max(...mountains.flatMap(({ heights }) => heights));
	const scale = Math.min(MAX_HEIGHT / Math.max(highest - lowest, 1), MAX_SCALE);
	const labelled = [];

	const placed = mountains.map((mountain, index) => {
		const base = count > 1 ? BACK_BASE + (FRONT_BASE - BACK_BASE) * index / (count - 1) : FRONT_BASE;
		const rise = Math.max(...mountain.heights) - lowest;
		const flattened = Math.min(MAX_HEIGHT * HEIGHTS[index] / Math.max(rise * scale, 1), 1);
		const width = SCENE.width * Math.max(mountain.distanceMeters / longest, MIN_WIDTH);
		const y = (height) => base - (height - lowest) * scale * flattened;
		const peak = (mountain.best[0]?.atMeters ?? mountain.distanceMeters / 2) / mountain.distanceMeters * width;
		// what is labelled should be far from the others
		const distance = (left) => Math.min(...labelled.map((other) => Math.abs(other - left - peak)), SCENE.width);
		const left = Array.from({ length: PLACES }, (_, place) => (SCENE.width - width) * place / (PLACES - 1))
			.reduce((best, candidate) => (distance(candidate) > distance(best) + 1 ? candidate : best));
		if (mountain.best.length > 0) {
			labelled.push(left + peak);
		}
		const line = mountain.heights.map((height, step) => [left + width * step / (mountain.heights.length - 1), y(height)]);
		const [start, end] = [line[0], line.at(-1)];
		// down to the valley beside it, or back the same way outside of the picture, which is visible while the page opens
		const slope = ([x, height], direction) => (x <= 1 || x >= SCENE.width - 1
			? line.filter(([other]) => other !== x).map(([other, otherHeight]) => [2 * x - other, otherHeight])
				.sort(([one], [other]) => direction * (one - other))
			: [...SLOPE.map((part) => [x + direction * Math.max((base - height) * 2.5, 1) * part, height + (base - height) * part * part * (3 - 2 * part)]),
				[x + direction * 2 * SCENE.width, base]]);
		const points = [...slope(start, -1).reverse(), ...line, ...slope(end, 1)];
		return {
			...mountain, points, color: COLORS[count][index],
			heightAt: (x) => heightAt(points, x),
			pointAt(meters) {
				const x = left + width * Math.min(meters / mountain.distanceMeters, 1);
				return [x, heightAt(points, x)];
			},
		};
	});
	return placed.map((mountain, index) => ({
		...mountain,
		range: visibleRange(mountain.points, placed.slice(index + 1).map(({ points }) => points)) ?? [0, 0],
	}));
}
