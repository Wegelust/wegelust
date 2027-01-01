import { loadAchievements } from "./api.js";
import { createCrown } from "./crown.js";
import { formatAscent, formatGradient, formatMeters } from "./format.js";
import { layOutMountains, SCENE } from "./mountains.js";
import { remember, remembered } from "./remembered.js";

const integer = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 0 });
const kilometers = (meters) => `${integer.format(meters / 1000)} km`;
const monthYear = new Intl.DateTimeFormat("de-DE", { month: "long", year: "numeric" });

/** Milliseconds for opening and closing, and the part of it that the upper and the left edge wait when closing. */
const TIME = 900;
const DELAY = 1 / 3;
/** Pixels at the bottom of the page for the totals. */
const FOOT = 68;
/** Up to this part of its radius the ellipse is clear, further outside the picture fades out. */
const CLEAR = 0.66;
const CLEAR_BACK = 0.8;
/** Of the heart, in units of the scene per second. */
const SPEED = { box: 110, page: 85 };
const SVG = "http://www.w3.org/2000/svg";

const mix = (from, to, part) => from + (to - from) * part;
const clamp = (value, low, high) => Math.min(Math.max(value, low), high);
/** How much of the section between `from` and `to` is done. */
const section = (part, from, to) => clamp((part - from) / (to - from), 0, 1);
/** A curve instead of a straight line, otherwise both ends of the fading would be visible. */
const smooth = (part) => part * part * (3 - 2 * part);
const STEPS = Array.from({ length: 11 }, (_, index) => index / 10);
const fadeOut = (clear) => STEPS.map((step) =>
	`rgb(0 0 0 / ${(1 - smooth(step)).toFixed(3)}) ${(mix(clear, 1, step) * 100).toFixed(1)}%`).join();
const fadeIn = (from, to) => STEPS.map((step) => `rgb(0 0 0 / ${smooth(step).toFixed(3)}) ${mix(from, to, step).toFixed(1)}px`).join();
const FADE = fadeOut(CLEAR);
const FADE_BACK = fadeOut(CLEAR_BACK);

/** Starts and ends slowly, like `cubic-bezier(0.42, 0, 0.25, 1)`. */
function ease(time) {
	let low = 0;
	let high = 1;
	for (let i = 0; i < 22; i++) {
		const u = (low + high) / 2;
		if (3 * u * (1 - u) ** 2 * 0.42 + 3 * u * u * (1 - u) * 0.25 + u ** 3 < time) {
			low = u;
		} else {
			high = u;
		}
	}
	return 3 * low * low * (1 - low) + low ** 3;
}

/** The heart of the logo with a crown, on two wheels. Each needs its own mask, a hidden one would hide the others. */
function createRider(id) {
	const rider = document.createElement("div");
	rider.className = "achievements-scene__rider";
	rider.innerHTML = `<svg viewBox="0 -24 64 82" aria-hidden="true">
		<defs><mask id="${id}" maskUnits="userSpaceOnUse" x="-10" y="-40" width="90" height="110">
			<path d="M-10-40H80V70H-10z" fill="#fff"/><circle cx="12" cy="47.5" r="13.5"/><circle cx="52" cy="47.5" r="13.5"/>
		</mask></defs>
		<g mask="url(#${id})"><g transform="rotate(12 32 40)">
			<path d="M32 55C16 43 9 35 9 23 9 8 27 5 32 17 37 5 55 8 55 23 55 35 48 43 32 55z" fill="var(--color-route)"/>
			<g class="achievements-scene__crown" fill="var(--color-logo-heart)">
				<path d="M18 5 14-13 25-5 32-19 39-5 50-13 46 5z" stroke="var(--color-logo-heart)" stroke-width="2.5" stroke-linejoin="round"/>
				<circle cx="13" cy="-15" r="3.2"/><circle cx="32" cy="-20" r="3.2"/><circle cx="51" cy="-15" r="3.2"/>
			</g>
		</g></g>
		<g fill="none" stroke="var(--color-sign-dark)" stroke-width="5"><circle cx="12" cy="47.5" r="8"/><circle cx="52" cy="47.5" r="8"/></g>
	</svg>`;
	return rider;
}

function drawMountains(scene, mountains, riderId) {
	const drawings = mountains.map(({ points, color }, index) => {
		const svg = document.createElementNS(SVG, "svg");
		svg.setAttribute("class", "achievements-scene__mountain");
		svg.setAttribute("viewBox", `0 ${SCENE.top} ${SCENE.width} ${SCENE.height}`);
		svg.setAttribute("preserveAspectRatio", "none");
		svg.setAttribute("aria-hidden", "true");
		svg.style.zIndex = index * 2;
		const path = document.createElementNS(SVG, "path");
		const line = points.map(([x, y]) => `${x.toFixed(1)} ${y.toFixed(1)}`).join("L");
		path.setAttribute("d", `M${points[0][0]} 900L${line}L${points.at(-1)[0]} 900z`);
		path.style.fill = `var(--color-mountain-${color})`;
		svg.append(path);
		return svg;
	});
	scene.replaceChildren(...drawings, ...(mountains.length > 0 ? [createRider(riderId)] : []));
}

const HEADINGS = {
	HIGHEST: (value) => `${formatMeters(value)}, dein höchster Punkt`,
	LONGEST: (value) => `${kilometers(value)}, deine längste Fahrt`,
	MOST_ASCENT: (value) => `${formatAscent(value)} an einem Tag`,
	LARGEST_CLIMB: (value) => `${formatAscent(value)} am Stück`,
	STEEPEST: (value) => `${formatGradient(value)} steil`,
	HARDEST: (value) => `So anstrengend wie ${kilometers(value)} im Flachen`,
};
const SHORT = {
	LONGEST: kilometers, MOST_ASCENT: formatAscent, LARGEST_CLIMB: (value) => `${formatAscent(value)} am Stück`,
	STEEPEST: (value) => `${formatGradient(value)} steil`,
};

function createLabel({ name, times, startedAt, best }) {
	const label = document.createElement("div");
	label.className = "achievements-label";
	const heading = document.createElement("strong");
	heading.textContent = HEADINGS[best[0].kind](best[0].value);
	const others = best.slice(1).filter(({ kind }) => SHORT[kind]).map(({ kind, value }) => SHORT[kind](value));
	const detail = document.createElement("span");
	if (others.length > 0) {
		detail.textContent = `${name}: ${others.join(", ")}`;
	} else if (times > 1) {
		detail.textContent = `${name}, ${times}-mal gefahren`;
	} else {
		detail.textContent = startedAt ? `${name}, ${monthYear.format(new Date(startedAt))}` : name;
	}
	label.append(heading, detail);
	return label;
}

/** Something to imagine the meters of ascent with, or null if there are too few. */
function comparison(ascentMeters) {
	const everests = ascentMeters / 8849;
	if (everests >= 2) {
		return `mehr als ${Math.floor(everests)}-mal der Everest`;
	}
	if (everests >= 1) {
		return everests >= 1.5 ? "mehr als anderthalbmal der Everest" : "höher als der Everest";
	}
	if (ascentMeters >= 2962) {
		return "höher als die Zugspitze";
	}
	return ascentMeters >= 1141 ? "höher als der Brocken" : null;
}

function createTotals({ distanceMeters, ascentMeters, waysMeters }) {
	const total = (value, text) => {
		const element = document.createElement("span");
		const strong = document.createElement("strong");
		strong.textContent = value;
		element.append(strong, text);
		return element;
	};
	const compared = comparison(ascentMeters);
	return [
		total(kilometers(distanceMeters), " gefahren"),
		total(formatAscent(ascentMeters), compared ? `, ${compared}` : " bergauf"),
		total(kilometers(waysMeters), " verschiedene Wege kennengelernt"),
	];
}

const overlap = (a, b) => a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top;

/**
 * The rides of the user as mountains: small in a box above their list, and on a page that covers everything but the
 * navigation. The page grows out of the box and moves back into it, while a heart rides along the mountains in both.
 *
 * @param background what is behind the page
 */
export function setupAchievements(tours, background) {
	const page = document.querySelector("#achievements");
	const pageScene = page.querySelector(".achievements-scene");
	const ground = page.querySelector(".achievements__ground");
	const title = document.querySelector("#achievements-title");
	const reason = document.querySelector("#achievements-reason");
	const hint = document.querySelector("#achievements-hint");
	const totals = document.querySelector("#achievements-totals");
	const labels = document.createElement("div");
	labels.className = "achievements-scene__labels";
	const calm = matchMedia("(prefers-reduced-motion: reduce)");

	/** It is replaced together with the list. */
	let box = null;
	let loading = null;
	/** The achievements that are shown, to notice whether others are the same. Null if none are known yet. */
	let shownText = null;
	let mountains = [];
	let paused = calm.matches || !remembered.achievements.animation;
	/** From 0, only the box, to 1, only the page. The upper and the left edge can be behind. */
	let shown = 0;
	let edge = 0;
	/** Whether the page has the shape for closing. */
	let closing = false;
	let target = 0;
	/** Where the box has been clicked, as parts of its size. */
	let origin = { x: 0.5, y: 0.5 };
	/** Counts movements, a new one ends the previous. */
	let movements = 0;
	/** The heart: on which mountain, in which direction, and where. */
	let on = 0;
	let way = 1;
	let position = 60;
	let speed = 70;
	const crown = createCrown();
	let frame = null;
	let last = 0;

	const boxVisible = () => Boolean(box?.isConnected && !box.hidden && !tours.hidden);

	/** How much of the box is above the panel, because the list has been scrolled. */
	const covered = () => clamp(tours.getBoundingClientRect().top - box.getBoundingClientRect().top, 0, box.offsetHeight);

	/** The part of the box that can be seen. */
	function visibleBox() {
		const { left, top, width, height } = box.getBoundingClientRect();
		const above = covered();
		return { left, top: top + above, width, height: height - above };
	}

	function fitBox() {
		if (boxVisible()) {
			box.style.setProperty("--box-covered", `${covered()}px`);
			place();
		}
	}

	function placeIn(scene) {
		const rider = scene.querySelector(".achievements-scene__rider");
		if (!rider) {
			return 0;
		}
		const { heightAt } = mountains[on];
		rider.style.setProperty("--rider-scale", mix(0.85, 1.12, mountains.length > 1 ? on / (mountains.length - 1) : 0.5));
		rider.style.zIndex = on * 2 + 1;
		const width = rider.offsetWidth;
		const x = position / SCENE.width * scene.clientWidth;
		const wheel = width * 20 / 64;
		const toY = (left) => (heightAt(left / scene.clientWidth * SCENE.width) - SCENE.top) / SCENE.height * scene.clientHeight;
		// both wheels stand on the mountain
		const left = toY(x - wheel);
		const right = toY(x + wheel);
		const angle = Math.atan2(right - left, 2 * wheel);
		rider.style.transform = `translate(${x - width / 2}px, ${(left + right) / 2 - width * 82 / 64}px) rotate(${angle}rad) scaleX(${way})`;
		rider.querySelector(".achievements-scene__crown").setAttribute("transform", crown.transform());
		return angle * way;
	}

	/** On the way both pictures are visible, the heart is at the same place in them. Returns the angle, negative for uphill. */
	function place() {
		if (shown < 1 && boxVisible()) {
			const angle = placeIn(box.querySelector(".achievements-scene"));
			if (shown === 0) {
				return angle;
			}
		}
		return shown > 0 ? placeIn(pageScene) : 0;
	}

	/** Continues on the next mountain, from the back to the front, where the last one ended. */
	function changeMountain() {
		on = (on + 1) % mountains.length;
		way = -way;
		position = mountains[on].range[way > 0 ? 0 : 1];
		crown.forgetSlope();
		place();
	}

	function ride(time) {
		frame = null;
		if (paused || mountains.length === 0 || (shown === 0 && !boxVisible())) {
			return;
		}
		const seconds = clamp(time - last, 0, 50) / 1000;
		last = time;
		const angle = place();
		// slow uphill, fast downhill, without jumps
		const goal = SPEED[shown > 0 ? "page" : "box"] * (angle < 0 ? 1 + angle * 0.75 : 1 + angle * 1.1);
		speed += (goal - speed) * Math.min(seconds * 2.5, 1);
		position += way * Math.max(speed, 25) * seconds;
		const scene = shown > 0 ? pageScene : box.querySelector(".achievements-scene");
		const riderWidth = scene.querySelector(".achievements-scene__rider").offsetWidth / scene.clientWidth * SCENE.width;
		crown.move(seconds, -angle, speed / riderWidth);
		const [start, end] = mountains[on].range;
		if (way > 0 ? position > end : position < start) {
			changeMountain();
		}
		frame = requestAnimationFrame(ride);
	}

	/** The heart only needs time while it can be seen. */
	function wake() {
		if (frame === null) {
			last = performance.now();
			frame = requestAnimationFrame(ride);
		}
	}

	function showPaused() {
		[box, page].forEach((element) => {
			const button = element?.querySelector(".achievements-pause");
			if (button) {
				button.classList.toggle("is-paused", paused);
				button.title = paused ? "Animation abspielen" : "Animation anhalten";
				button.setAttribute("aria-label", button.title);
			}
		});
	}

	/** Labels keep clear of each other, of the title and of dark mountains. Those without space are left out. */
	function placeLabels() {
		const width = innerWidth;
		const sceneTop = innerHeight * 0.4;
		const sceneHeight = innerHeight - FOOT - sceneTop;
		const toPixels = ([x, y]) => [x / SCENE.width * width, sceneTop + (y - SCENE.top) / SCENE.height * sceneHeight];
		const intro = page.querySelector(".achievements__intro").getBoundingClientRect();
		const texts = [{ left: intro.left, right: intro.right, top: 0, bottom: intro.bottom + 8 }];
		const stems = [];
		const darkBelow = (left, right) => Math.min(...mountains.filter(({ color }) => color > 2).flatMap(({ heightAt }) =>
			STEPS.map((step) => toPixels([0, heightAt(mix(left, right, step) / width * SCENE.width)])[1])));
		const labelled = mountains.filter(({ best }) => best.length > 0);
		labels.replaceChildren(...labelled.map(createLabel));
		[...labels.children].forEach((label, index) => {
			const point = labelled[index].pointAt(labelled[index].best[0].atMeters);
			const [x, y] = toPixels(point);
			const { offsetWidth, offsetHeight } = label;
			const isLeft = x + offsetWidth > width - 16;
			label.classList.toggle("is-left", isLeft);
			const left = isLeft ? x - offsetWidth : x;
			for (let stem = 28; y - stem - offsetHeight > 0; stem += 8) {
				const text = { left: left - 12, right: left + offsetWidth + 12, top: y - stem - offsetHeight - 6, bottom: y - stem + 6 };
				const line = { left: x - 4, right: x + 4, top: y - stem, bottom: y };
				if (text.bottom < darkBelow(left, left + offsetWidth) && !texts.some((other) => overlap(other, text) || overlap(other, line))
					&& !stems.some((other) => overlap(other, text))) {
					texts.push(text);
					stems.push(line);
					label.style.left = `${point[0] / SCENE.width * 100}%`;
					label.style.top = `${(point[1] - SCENE.top) / SCENE.height * 100}%`;
					label.style.paddingBottom = `${stem}px`;
					return;
				}
			}
			label.hidden = true;
			label.style.display = "none";
		});
	}

	/** The page lies above the box and is seen through a mask with soft edges. */
	function showMask(boxRect) {
		if (shown === 0 || shown === 1) {
			page.style.maskImage = "none";
			page.style.opacity = 1;
			return;
		}
		const [width, height] = [innerWidth, innerHeight];
		page.style.maskComposite = "intersect";
		if (closing) {
			// The whole page moves into the box. It has straight, soft edges at the top and on the left, the other side is the arc of
			// an ellipse around its upper left corner. At first that is outside of the window, as the page has to be complete there.
			const size = 1 + 0.27 * section(shown, 0, 0.3) + (Math.SQRT2 / CLEAR_BACK - 1.27) * section(shown, 0.5, 1) ** 2;
			// softest on half of the way. In the end the upper edge is as sharp as the one of the box
			const soft = 85 * 4 * edge * (1 - edge);
			const top = mix(boxRect.top, 0, edge);
			page.style.maskImage = `radial-gradient(${mix(boxRect.width, width, shown) * size}px ${mix(boxRect.height, height, shown) * size}px `
				+ `at ${mix(boxRect.left, 0, shown)}px ${mix(boxRect.top, 0, shown)}px, ${FADE_BACK}), `
				+ `linear-gradient(${fadeIn(top - soft, top + soft)}), linear-gradient(90deg, ${fadeIn(0, 2 * mix(boxRect.left, 0, edge))})`;
			page.style.opacity = section(shown, 0, 0.06);
			return;
		}
		// Half of an ellipse, which grows from the point that was clicked. Its straight side soon arrives at the edge of the box and goes
		// on to the one of the window from there. In the end the clear part reaches the right corners of the window.
		const left = mix(mix(boxRect.left + origin.x * boxRect.width, boxRect.left, Math.sin(section(shown, 0, 0.3) * Math.PI / 2)), 0, shown);
		const top = mix(boxRect.top + origin.y * boxRect.height, height / 2, shown);
		const radiusX = width * 1.25 / CLEAR * shown;
		const soft = Math.min(left, radiusX * 0.25);
		page.style.maskImage = `radial-gradient(${radiusX}px ${height / 2 / 0.6 / CLEAR * shown}px at ${left}px ${top}px, ${FADE}), `
			+ `linear-gradient(90deg, ${fadeIn(left - soft, left + soft)})`;
		page.style.opacity = 1;
	}

	/** The mountains of the page grow from the ones in the box with the same movement. */
	function render(part, edgePart = part) {
		shown = part;
		edge = edgePart;
		page.hidden = shown === 0;
		const middle = { top: innerHeight / 2, bottom: innerHeight / 2, left: 0, right: 0, width: 0, height: 0 };
		const boxRect = boxVisible() ? visibleBox() : middle;
		const sceneRect = boxVisible() ? box.querySelector(".achievements-scene").getBoundingClientRect() : middle;
		showMask(boxRect);
		const top = mix(sceneRect.top, innerHeight * 0.4, shown);
		const bottom = mix(sceneRect.bottom, innerHeight - FOOT, shown);
		const left = mix(sceneRect.left, 0, shown);
		pageScene.style.top = `${top}px`;
		pageScene.style.left = `${left}px`;
		pageScene.style.width = `${mix(sceneRect.right, innerWidth, shown) - left}px`;
		pageScene.style.height = `${bottom - top}px`;
		pageScene.style.setProperty("--rider-size", `${mix(25.6, clamp(innerWidth * 0.062, 56, 112), shown)}px`);
		ground.style.height = `${innerHeight - bottom + 1}px`;
		[[".achievements__intro", 0.6, 0.95], [".achievements-pause", 0.6, 0.95], [".achievements__totals", 0.7, 1]]
			.forEach(([selector, from, to]) => {
				page.querySelector(selector).style.opacity = section(shown, from, to);
			});
		labels.style.opacity = section(shown, 0.8, 1);
		const boxRider = box?.querySelector(".achievements-scene__rider");
		if (boxRider) {
			boxRider.style.opacity = 1 - section(shown, 0, 0.1);
		}
		place();
	}

	/** Shows or hides the page. Turning around on the way goes back the same way. */
	function toggle(open, { animate = true } = {}) {
		if (target === Number(open) && (animate || shown === target)) {
			return;
		}
		target = Number(open);
		const movement = ++movements;
		const [from, fromEdge] = [shown, edge];
		if (from === 0 || from === 1) {
			closing = !open;
		}
		page.inert = !open;
		// nobody should get to what is covered
		tours.inert = open;
		background.inert = open;
		const finish = () => {
			render(target);
			if (open) {
				page.focus({ preventScroll: true });
			} else if (animate) {
				box?.querySelector("a")?.focus({ preventScroll: true });
			}
			wake();
		};
		if (!animate || calm.matches || !boxVisible()) {
			finish();
			return;
		}
		const time = TIME * Math.max(Math.abs(target - from), 0.35);
		const start = performance.now();
		const step = (now) => {
			if (movement !== movements) {
				return;
			}
			const part = clamp((now - start) / time, 0, 1);
			if (part === 1) {
				finish();
				return;
			}
			const edgePart = closing && !open ? section(part, DELAY, 1) : part;
			render(mix(from, target, ease(part)), mix(fromEdge, target, ease(edgePart)));
			requestAnimationFrame(step);
		};
		render(from, fromEdge);
		wake();
		requestAnimationFrame(step);
	}

	function showBox() {
		if (box) {
			// empty while nothing is known yet
			box.hidden = shownText !== null && mountains.length === 0;
			drawMountains(box.querySelector(".achievements-scene"), mountains, "achievements-gap-box");
		}
	}

	function show(achievements) {
		mountains = layOutMountains(achievements.mountains);
		on = 0;
		way = 1;
		position = 60;
		const isEmpty = achievements.rides === 0;
		title.textContent = isEmpty ? "Deine Erfolge" : achievements.title.name;
		reason.textContent = isEmpty ? "Sobald du Fahrten importiert hast, erscheinen sie hier als Berge." : achievements.title.reason;
		hint.hidden = mountains.length === 0;
		page.querySelector(".achievements-pause").hidden = mountains.length === 0;
		totals.replaceChildren(...(isEmpty ? [] : createTotals(achievements)));
		drawMountains(pageScene, mountains, "achievements-gap-page");
		pageScene.append(labels);
		showBox();
		const { hidden } = page;
		page.hidden = false;
		placeLabels();
		page.hidden = hidden;
		render(shown, edge);
		wake();
	}

	/** Shows achievements from the server. If they are the same as before, the heart goes on where it is. */
	function showNew(achievements) {
		const text = JSON.stringify(achievements);
		if (text !== shownText) {
			shownText = text;
			show(achievements);
		}
	}

	/** Asks for the current ones, unless their answer is already on its way. */
	async function load() {
		if (loading) {
			return;
		}
		const request = loadAchievements();
		loading = request;
		try {
			const achievements = await request;
			if (loading === request) {
				loading = null;
				if (box) {
					box.dataset.achievements = JSON.stringify(achievements);
					delete box.dataset.outdated;
				}
				showNew(achievements);
			}
		} catch (error) {
			if (loading === request) {
				loading = null;
				// this page covers what is told next to the navigation
				reason.textContent = error.message;
			}
		}
	}

	/** Has to be called when the list is about to be loaded and its placeholder is visible. The mountains do not wait for the list. */
	function showPlaceholder() {
		box = tours.querySelector(".achievements-box");
		showBox();
		showPaused();
		fitBox();
		wake();
	}

	/** Has to be called when the list has been replaced. It contains what the server has calculated before. */
	function update() {
		box = tours.querySelector("#achievements-box");
		const known = box?.dataset.achievements;
		if (box) {
			showBox();
			showPaused();
			if (known) {
				showNew(JSON.parse(known));
			} else {
				// not empty while they are calculated for the first time
				box.hidden = false;
			}
			fitBox();
		}
		if (!box && target === 0 && page.hidden) {
			return;
		}
		wake();
		if (known && !box.dataset.outdated) {
			// an answer that is still on its way is not newer
			loading = null;
			return;
		}
		load();
	}

	tours.addEventListener("click", (event) => {
		const link = event.target.closest(".achievements-box__open");
		if (link) {
			const rect = visibleBox();
			// with the keyboard there is no point, then it is the middle
			origin = event.detail > 0
				? { x: (event.clientX - rect.left) / rect.width, y: (event.clientY - rect.top) / rect.height } : { x: 0.5, y: 0.5 };
		}
	});
	tours.addEventListener("scroll", fitBox, { passive: true });
	document.addEventListener("click", (event) => {
		if (event.target.closest(".achievements-pause")) {
			paused = !paused;
			remember("achievements", { animation: !paused });
			showPaused();
			wake();
		}
	});
	window.addEventListener("resize", () => {
		if (shown > 0) {
			render(shown, edge);
		}
		if (!page.hidden) {
			placeLabels();
		}
		place();
	});
	showPaused();
	if (!tours.querySelector("#achievements-box")) {
		// so that they are already there when the list is opened
		load();
	}

	return {
		toggle,
		update,
		showPlaceholder,
		/** Rides have changed, so an answer that is still on its way is outdated. */
		forget() {
			loading = null;
		},
	};
}
