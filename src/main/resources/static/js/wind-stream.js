/**
 * How the arrows for the wind look and move. A stream of them runs through a short lane that stays where it is. They keep their speed
 * and their distance. How visible an arrow is depends only on where in the lane it is, and the one in front fades exactly as much as
 * the next one appears. So there is always the same amount of arrow to see, and nothing flickers.
 */

/** In km/h. From then on arrows do not get any faster or larger. */
const STRONGEST = 90;
/** The part of the distance between two arrows over which one appears and the one in front of it fades. */
const FADE = 0.8;
/** In pixels per second, for no wind and in addition for the strongest. The exponent keeps 20, 40, 60 and 80 km/h apart. */
const SPEED = { least: 6, more: 36, exponent: 1.4 };
/** From one arrow to the next one in the same lane, in pixels. */
const DISTANCE = { least: 30, more: 22 };
/** In the middle of the lane. Weak wind is paler. */
const OPACITY = { least: 0.7, more: 0.3 };
/** Width of the shaft at its end, compared to the one at the head. */
const TAPER = 0.35;
/** The golden ratio spreads any number of places evenly, so that neighbors never appear at the same time. */
const STAGGER = 0.618034;
/** Between the middle of the route and the tip of an arrow that does not move, in pixels. */
const STILL_MARGIN = 10;
/** Pixels of the picture of an arrow for each one on the map, so that it stays sharp when it is turned. */
const SPRITE_SCALE = 3;

const clamp = (value, low, high) => Math.min(Math.max(value, low), high);
/** From 0 to 1 without a sudden start or end. smooth(x) + smooth(1 - x) is always 1. */
export const smooth = (value) => value * value * (3 - 2 * value);

/** Everything about the arrows of a place that depends on the gusts, in pixels and seconds. */
export function lookOf(gusts) {
	const strength = clamp(gusts / STRONGEST, 0, 1);
	const distance = DISTANCE.least + DISTANCE.more * strength;
	const fade = FADE * distance;
	return {
		length: 13 + 17 * strength, width: 1.6 + 2.4 * strength, head: 6 + 6 * strength,
		opacity: OPACITY.least + OPACITY.more * strength,
		speed: SPEED.least + SPEED.more * strength ** SPEED.exponent,
		// the lane is from where an arrow begins to appear until it has disappeared
		distance, fade, lane: distance + fade,
	};
}

/** Where the stream of a place begins, from 0 to 1. */
export const firstPhase = (index) => (index * STAGGER) % 1;
/** The phase after some seconds. It is the way of the last arrow, as a part of the distance to the next one. */
export const nextPhase = (phase, { speed, distance }, seconds) => (phase + (seconds * speed) / distance) % 1;

const visibility = (way, { lane, fade }) => smooth(clamp(Math.min(way, lane - way) / fade, 0, 1));
/** The arrows of a place with their `way` through the lane, the one in front first, so that the one behind it is drawn above. */
export const streamAt = (phase, look) => [phase + 1, phase].map((steps) => steps * look.distance).filter((way) => way < look.lane)
	.map((way) => ({ way, opacity: visibility(way, look) * look.opacity }));

/**
 * How far the tip of an arrow gets in the direction of the wind, if it stops in front of the route. The place has a distance to the
 * route, its `gap`, and `parallel` is 1 if the wind blows along the route. Then whatever has this `size` is centered there.
 */
const tipBefore = (margin, parallel, gap, size) => Math.min((gap - margin) / Math.max(Math.sqrt(1 - parallel ** 2), 0.01), size / 2);
/** Where an arrow has completed its lane. Its tip is in the middle of the route then, and it is not visible any more. */
export const laneEnd = (parallel, { length, lane }, gap) => tipBefore(0, parallel, gap, length + lane);
/** Without motion there is one arrow, clearly visible. */
export const stillTip = (parallel, { length }, gap) => tipBefore(STILL_MARGIN, parallel, gap, length);

/** The outline of an arrow with its tip at 0/0, pointing to the right. The shaft gets thinner towards its end. */
function arrowPath({ length, width, head }) {
	const path = new Path2D();
	const [back, half] = [width / 2, head * 0.6];
	path.moveTo(-1, 0);
	path.lineTo(-head, -half);
	path.lineTo(-head, -back);
	path.lineTo(-length, -back * TAPER);
	path.lineTo(-length, back * TAPER);
	path.lineTo(-head, back);
	path.lineTo(-head, half);
	path.closePath();
	return path;
}

const sprites = new Map();

/** A picture of the arrow. Drawn directly, its border and its body would shine through each other while it fades. */
function spriteOf(gusts, color) {
	const strength = clamp(Math.round(gusts), 0, STRONGEST);
	const key = `${strength} ${color}`;
	if (!sprites.has(key)) {
		const look = lookOf(strength);
		const [wide, high] = [Math.ceil(look.length) + 8, Math.ceil(look.head * 1.2) + 10];
		const picture = document.createElement("canvas");
		picture.width = wide * SPRITE_SCALE;
		picture.height = high * SPRITE_SCALE;
		const pen = picture.getContext("2d");
		pen.scale(SPRITE_SCALE, SPRITE_SCALE);
		pen.translate(wide - 4, high / 2);
		pen.lineJoin = "round";
		const path = arrowPath(look);
		pen.strokeStyle = "#ffffff";
		pen.lineWidth = 4;
		pen.stroke(path);
		pen.strokeStyle = color;
		pen.fillStyle = color;
		pen.lineWidth = 1.2;
		pen.stroke(path);
		pen.fill(path);
		sprites.set(key, { picture, wide, high });
	}
	return sprites.get(key);
}

/** With its tip at a distance from the origin, pointing to the right. */
export function drawArrow(context, tip, gusts, color, opacity) {
	const { picture, wide, high } = spriteOf(gusts, color);
	context.globalAlpha = opacity;
	context.drawImage(picture, tip - (wide - 4), -high / 2, wide, high);
}
