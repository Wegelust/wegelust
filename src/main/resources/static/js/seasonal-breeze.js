/** A small thank you: what flies through the air at this time of the year drifts away from a button. */

const COUNT = 14;
/** Between one of them and the next. */
const DELAY_MILLIS = 45;

const turned = (angles, shape) => angles.map((angle) => `<g transform="rotate(${angle} 12 12)">${shape}</g>`).join("");
const steps = (count) => Array.from({ length: count }, (_, i) => i * 360 / count);
const veins = (path) => `<path d="${path}" fill="none" stroke="#fff" stroke-opacity=".45" stroke-width="1.1" stroke-linecap="round"/>`;

const leaf = (color) => `<path d="M3 21C2 9 9 2 21 3c1 12-6 19-18 18z" fill="${color}"/>${veins("M3 21 15 9M8 16v-5M11 13h5")}`;
const petal = (color) => `<path d="M12 22C4 17 3 8 8 3l4 3 4-3c5 5 4 14-4 19z" fill="${color}"/>
	<path d="M12 20v-9" stroke="#d6527f" stroke-opacity=".45" stroke-width="1.2" stroke-linecap="round"/>`;
const blossom = `<g fill="#fcd9e5" stroke="#e58aab" stroke-width=".6">${turned(steps(5), '<path d="M12 12C7 8 8 2 12 2s5 6 0 10z"/>')}</g>
	<circle cx="12" cy="12" r="2.2" fill="#f5a800"/>`;
const daisy = `<g fill="#fff" stroke="#9fb3a8" stroke-width=".7">${turned(steps(9), '<ellipse cx="12" cy="5.5" rx="2.1" ry="4.6"/>')}</g>
	<circle cx="12" cy="12" r="3.4" fill="#f5a800"/>`;
const dandelionSeed = `<g fill="none" stroke="#6f8579" stroke-width=".9" stroke-linecap="round"><path d="M12 12v9"/>
	${turned([-70, -45, -22, 0, 22, 45, 70], '<path d="M12 12V3"/>')}</g><ellipse cx="12" cy="21.5" rx="1.1" ry="2" fill="#7a5c3a"/>`;
const maple = (color) => `<path fill="${color}" d="m12 1 2.4 4.6 2.8-1.4-.7 5.6 3-2.6.9 2.1 3.1-.4-1.9 4.1L23 14.3l-5.4 3.8.6 2.1-5.5-.8.2
	4.1h-1.8l.2-4.1-5.5.8.6-2.1L1 14.3 2.4 13 .5 8.9l3.1.4.9-2.1 3 2.6-.7-5.6 2.8 1.4z"/>${veins("M12 19V8M12 15l5-4M12 15l-5-4")}`;
const oak = (color) => `<path fill="${color}" d="M12 22c-1-2-5-1-5-4-3-1-2-4 0-5-3-2-1-5 1-5-1-3 1-6 4-6s5 3 4 6c2 0 4 3 1 5 2 1 3 4 0 5 0 3-4 2-5 4z"/>
	${veins("M12 23V6M12 17l3-2M12 17l-3-2M12 11.5l2.6-1.8M12 11.5 9.4 9.7")}`;
const snowflake = (color) => `<g fill="none" stroke="${color}" stroke-width="1.7" stroke-linecap="round">
	${turned(steps(6), '<path d="M12 12V2M12 6 9 3.5M12 6l3-2.5"/>')}</g>`;
const snow = (color) => `<circle cx="12" cy="12" r="6" fill="${color}"/>`;

/**
 * Ranges in pixels: the `size`, how high the wind lifts them at first (`up`), how far below the button they end (`down`) and how
 * `far` to the left. They swing by `sway` on the way and turn by up to `turn` degrees.
 */
const SPRING = {
	shapes: [petal("#f7a8c4"), petal("#fbc6d8"), petal("#f08bb0"), petal("#fbc6d8"), blossom, leaf("#8fcf6a")],
	size: [11, 19], up: [20, 70], down: [-20, 90], far: [120, 360], sway: 12, turn: 260, millis: [2300, 3100],
};
const SUMMER = {
	shapes: [leaf("#00704a"), leaf("#3f8f3f"), leaf("#6fae3e"), daisy, dandelionSeed, dandelionSeed],
	size: [13, 20], up: [30, 80], down: [-40, 70], far: [120, 360], sway: 9, turn: 170, millis: [2400, 3200],
};
const AUTUMN = {
	shapes: [maple("#c8401f"), maple("#e07b1a"), maple("#f5a800"), oak("#a8551c"), oak("#c98a1e"), leaf("#d9822b")],
	size: [15, 23], up: [35, 80], down: [40, 150], far: [120, 380], sway: 14, turn: 420, millis: [2100, 2900],
};
const WINTER = {
	shapes: [snowflake("#6ea8d8"), snowflake("#8fc0e6"), snowflake("#5b93c7"), snow("#b9d8f0"), snow("#a5cbea")],
	size: [10, 19], up: [14, 50], down: [40, 150], far: [60, 340], sway: 16, turn: 70, millis: [2900, 3900],
};
/** Seeds of dandelions rise and stay upright. */
const RISING = { down: [-120, -70], turn: 40 };

/** Whole months, December belongs to the winter. */
const seasonOf = (date) => [WINTER, SPRING, SUMMER, AUTUMN][Math.floor(((date.getMonth() + 1) % 12) / 3)];
const between = ([from, to]) => from + Math.random() * (to - from);

function fly(layer, x, y, season, shape, delay) {
	const { size, up, down, far, sway, turn, millis } = shape === dandelionSeed ? { ...season, ...RISING } : season;
	const [width, height, end, distance] = [size, up, down, far].map(between);
	const angle = (Math.random() < 0.5 ? -1 : 1) * between([turn / 2, turn]);
	const timing = { duration: between(millis), delay, fill: "both" };
	// one is blown away, the other one inside of it swings and turns
	const outer = document.createElement("div");
	outer.className = "breeze__piece";
	const inner = document.createElement("div");
	inner.style.width = `${width}px`;
	inner.innerHTML = `<svg viewBox="0 0 24 24">${shape}</svg>`;
	outer.append(inner);
	layer.append(outer);
	const swing = (offset, dy, part) => ({ offset, transform: `translate(-50%, -50%) translateY(${dy}px) rotate(${angle * part}deg)` });
	inner.animate([swing(0, 0, 0), swing(0.35, sway, 0.35), swing(0.7, -0.7 * sway, 0.7), swing(1, 0, 1)], { ...timing, easing: "ease-in-out" });
	const at = (dx, dy, scale) => `translate(${x + dx}px, ${y + dy}px) scale(${scale})`;
	return outer.animate([
		{ transform: at(0, 0, 0.2), opacity: 0, easing: "cubic-bezier(.2, .6, .5, 1)" },
		{ transform: at(-0.25 * distance, -height, 1), opacity: 1, offset: 0.24, easing: "cubic-bezier(.4, 0, .7, .8)" },
		{ transform: at(-0.75 * distance, 0.6 * end - 0.4 * height, 1), opacity: 1, offset: 0.74 },
		{ transform: at(-distance, end, 0.9), opacity: 0 },
	], timing).finished;
}

/** Starts at the element, in front of everything but without being in the way. Nothing happens for those who prefer less motion. */
export async function blowFrom(element) {
	if (matchMedia("(prefers-reduced-motion: reduce)").matches) {
		return;
	}
	const { left, top, width, height } = element.getBoundingClientRect();
	const layer = document.createElement("div");
	layer.className = "breeze";
	layer.setAttribute("aria-hidden", "true");
	document.body.append(layer);
	const season = seasonOf(new Date());
	await Promise.allSettled(Array.from({ length: COUNT }, (_, i) =>
		fly(layer, left + width / 2, top + height / 2, season, season.shapes[i % season.shapes.length], i * DELAY_MILLIS)));
	layer.remove();
}
