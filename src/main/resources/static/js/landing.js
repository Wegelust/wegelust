import { BLOWING, createCloud, WIND_UP } from "./cloud.js";
import { createCrown } from "./crown.js";
import { createRider } from "./rider.js";

/** The heart starts when the way comes into the window from below, and arrives before it leaves it. In heights of the window. */
const START = 0.9;
const END = 0.25;
/** How quickly the heart follows while one scrolls slowly, per second. */
const FOLLOWING = 2.5;
/** How quickly it changes its speed, per second. Four times as much as above, with less it would ride too far and turn around. */
const AGILITY = 10;
/** It never gets faster, however fast one scrolls, in its widths per second. Where only a part of the way is visible it has to keep up. */
const MAX_SPEED = { WIDE: 4, SWIPED: 7.5, PINNED: 7.5 };
/** While the page is pinned: the heart starts when the stage is that far below its place, in heights of the window. */
const EARLY = 0.35;
/** The part of the scrolling for a station during which the heart waits on it, so that one can read. */
const WAIT = 0.4;
/** A station appears when the heart is that close, in widths of its sign. */
const NEAR = 1.1;
/** Its text disappears when the heart is that far behind it. */
const PASSED = 1.6;
/** The same width as in the style. */
const NARROW = matchMedia("(max-width: 47.99rem)");
/** How much slower it is uphill and faster downhill. */
const SLOPE = 0.35;
/** How far the heart stays away from both ends of the line, in its widths, so that it is never cut off. */
const MARGIN = 0.65;
/** The hill that leads over a station, in heights and widths of its sign. */
const HILL = { height: 0.55, halfWidth: 0.78 };
/** Seconds that the crown gets to calm down after the heart has stopped. */
const CALM = 2;
/** In pixels per second. Slower is no reason to turn around. */
const TURNING_SPEED = 15;
const SAMPLES = 240;
/**
 * The mouse becomes a cloud when it is that close to the heart, or to any place where the heart could be on the line. It starts to
 * take breath at the second distance from the heart and has all of it at the last one. In widths of the heart.
 */
const CLOUD = { near: 3.5, breathing: 12, full: 1.2 };
/** From the line to the middle of the heart, in its widths. */
const HEART_MIDDLE = 41 / 64;
/** It looks at the heart, but above it only slightly down, otherwise it would stand on its head. Its wind is steeper. In degrees. */
const MAX_TILT = { cloud: 26, wind: 75 };
/** What its wind does to the heart, in widths of the heart and seconds. Without all its breath the cloud is weaker. */
const WIND = { acceleration: 22, weakest: 0.4 };
/** How the heart gets slower afterwards: the faster the more, and always a bit, so that it stops in the end. */
const ROLLING = { drag: 0.8, friction: 0.7 };
/** How much of its speed is left when it turns around at an end of the line. */
const REBOUND = 0.5;

const clamp = (value, low, high) => Math.min(Math.max(value, low), high);

/**
 * The heart of the logo rides along the line of the stations, as far as the page is scrolled. On a narrow window only one
 * station is visible at a time, then the page is pinned until the heart has been at all of them. If that is not possible the
 * way is swiped.
 *
 * Where the whole way is visible, a mouse close to the line becomes a cloud that blows the heart away with a click. From then on the
 * heart no longer follows the scrolling, which would bring it back at once.
 */
function setupStations(journey) {
	const stage = journey.querySelector(".journey__stage");
	const stations = journey.querySelector(".stations");
	const track = stations.querySelector(".stations__track");
	const line = track.querySelector(".stations__line");
	const items = [...track.querySelectorAll(".stations__item")];
	const signs = items.map((item) => item.querySelector(".stations__sign"));
	const rider = createRider("stations-rider");
	const drawnCrown = rider.querySelector(".rider__crown");
	const crown = createCrown();
	track.append(rider);

	/** Of the line, as parts of its width and height. They go from left to right. */
	const path = line.querySelector("path");
	const box = line.viewBox.baseVal;
	const points = Array.from({ length: SAMPLES + 1 }, (_, index) => {
		const { x, y } = path.getPointAtLength(path.getTotalLength() * index / SAMPLES);
		return [x / box.width, y / box.height];
	});

	const calm = matchMedia("(prefers-reduced-motion: reduce)");
	/** WIDE, SWIPED or PINNED. */
	let mode = "WIDE";
	let size;
	let position = null;
	let speed = 0;
	let slope = 0;
	let way = 1;
	let frame = null;
	let last = 0;
	let calmSince = 0;
	const cloud = createCloud();
	/** Where the mouse is in the window, null if it is not there or on something else that can be clicked. */
	let mouse = null;
	/** How the cloud looks and blows, see there, null without one. */
	let aim = null;
	/** The last wind. As soon as there was one, the heart does not follow the scrolling. */
	let wind = null;

	/** The page is only pinned if the whole stage fits into the window. */
	function chooseMode() {
		journey.classList.toggle("is-pinned", NARROW.matches && !calm.matches);
		const height = stage.offsetHeight;
		if (height > document.documentElement.clientHeight) {
			journey.classList.remove("is-pinned");
		}
		mode = !NARROW.matches ? "WIDE" : journey.classList.contains("is-pinned") ? "PINNED" : "SWIPED";
		journey.style.setProperty("--stage-height", `${height}px`);
		track.style.transform = "";
		if (mode === "PINNED") {
			stations.scrollLeft = 0;
		}
	}

	function measure() {
		const { left } = track.getBoundingClientRect();
		size = {
			width: track.clientWidth, visible: stations.clientWidth, height: line.clientHeight, rider: rider.offsetWidth,
			sign: signs[0].offsetWidth,
			signs: signs.map((sign) => {
				const bounds = sign.getBoundingClientRect();
				return bounds.left - left + bounds.width / 2;
			}),
		};
	}

	/** From the top of the track, in pixels. */
	function lineAt(x) {
		const part = clamp(x / size.width, 0, 1);
		const next = clamp(points.findIndex(([at]) => at >= part), 1, SAMPLES);
		const [fromX, fromY] = points[next - 1];
		const [toX, toY] = points[next];
		return (fromY + (toY - fromY) * (part - fromX) / (toX - fromX)) * size.height;
	}

	/** Where the heart rides: on the line, and over the stations. */
	function heightAt(x) {
		const hills = size.signs.map((sign) => Math.abs(x - sign) / (size.sign * HILL.halfWidth)).filter((distance) => distance < 1)
			.map((distance) => size.sign * HILL.height * (1 + Math.cos(distance * Math.PI)) / 2);
		return lineAt(x) - Math.max(0, ...hills);
	}

	/** From one station to the next, with a stop at each. */
	function pinnedGoal(margin) {
		const height = document.documentElement.clientHeight;
		const { top, bottom } = journey.getBoundingClientRect();
		const place = parseFloat(getComputedStyle(stage).top);
		const start = place + EARLY * height;
		const length = bottom - top - stage.offsetHeight + EARLY * height;
		const part = clamp((start - top) / length, 0, 1) * size.signs.length;
		const index = Math.min(Math.floor(part), size.signs.length - 1);
		const from = index === 0 ? margin : size.signs[index - 1];
		return from + (size.signs[index] - from) * Math.min((part - index) / (1 - WAIT), 1);
	}

	function goal() {
		const margin = MARGIN * size.rider;
		if (mode === "PINNED") {
			return pinnedGoal(margin);
		}
		const part = mode === "SWIPED" ? stations.scrollLeft / (stations.scrollWidth - stations.clientWidth)
			: (START * innerHeight - track.getBoundingClientRect().top) / ((START - END) * innerHeight);
		return margin + clamp(part, 0, 1) * (size.width - 2 * margin);
	}

	/** Returns the slope in the direction of the ride, uphill is positive. */
	function place() {
		const wheel = size.rider * 20 / 64;
		const left = heightAt(position - wheel);
		const right = heightAt(position + wheel);
		const angle = Math.atan2(right - left, 2 * wheel);
		rider.style.transform = `translate(${position - size.rider / 2}px, ${(left + right) / 2 - size.rider * 82 / 64}px) rotate(${angle}rad) scaleX(${way})`;
		drawnCrown.setAttribute("transform", crown.transform());
		if (mode === "PINNED") {
			// the heart stays in the middle, the way moves below it
			track.style.transform = `translateX(${size.visible / 2 - position}px)`;
			track.style.setProperty("--ridden", `${position}px`);
			items.forEach((item, index) => {
				item.classList.toggle("is-reached", position > size.signs[index] - NEAR * size.sign);
				item.classList.toggle("is-passed", position > size.signs[index] + PASSED * size.sign);
			});
		}
		return -angle * way;
	}

	/** From the mouse to the closest place of the heart on the line, in widths of the heart. */
	function distanceToLine() {
		const { left, top } = track.getBoundingClientRect();
		const x = clamp(mouse.x - left, 0, size.width);
		return Math.hypot(mouse.x - left - x, mouse.y - top - lineAt(x) + HEART_MIDDLE * size.rider) / size.rider;
	}

	/** Shows the cloud if the mouse is close to the line or to the heart. It stays until it has blown. */
	function updateCloud() {
		const { left, top, width, height } = rider.getBoundingClientRect();
		const x = mouse ? left + width / 2 - mouse.x : Infinity;
		const y = mouse ? top + height / 2 - mouse.y : Infinity;
		const distance = Math.hypot(x, y) / size.rider;
		const blowing = aim && wind && performance.now() < wind.end;
		if (!mouse || mode !== "WIDE" || calm.matches || !(blowing || Math.min(distance, distanceToLine()) < CLOUD.near)) {
			aim = null;
			cloud.hide();
			return;
		}
		if (!blowing) {
			aim = {
				// does not turn around all the time right above the heart
				direction: aim && Math.abs(x) < size.rider / 4 ? aim.direction : Math.sign(x) || way,
				breath: clamp((CLOUD.breathing - distance) / (CLOUD.breathing - CLOUD.full), 0, 1),
			};
		}
		const angle = Math.atan2(y, x * aim.direction) * 180 / Math.PI;
		aim.tilt = clamp(angle, -MAX_TILT.cloud, MAX_TILT.cloud);
		aim.windTilt = clamp(angle, -MAX_TILT.wind, MAX_TILT.wind);
		cloud.show(mouse.x, mouse.y, aim);
	}

	function blow() {
		const now = performance.now();
		if (wind && now < wind.end) {
			return;
		}
		wind = {
			start: now + WIND_UP, end: now + WIND_UP + BLOWING,
			acceleration: aim.direction * WIND.acceleration * (WIND.weakest + (1 - WIND.weakest) * aim.breath),
		};
		cloud.blow();
		wake();
		// it may be awake but about to fall asleep, before the wind starts
		calmSince = now;
	}

	/** Away from the cloud, then it rolls until it stops. */
	function roll(time, seconds) {
		if (time >= wind.start && time < wind.end) {
			speed += wind.acceleration * size.rider * seconds;
		}
		speed *= Math.exp(-ROLLING.drag * seconds);
		speed = Math.sign(speed) * Math.max(Math.abs(speed) - ROLLING.friction * size.rider * seconds, 0);
		position += speed * seconds;
		const margin = MARGIN * size.rider;
		const inside = clamp(position, margin, size.width - margin);
		if (inside !== position) {
			position = inside;
			speed *= -REBOUND;
		}
	}

	function follow(seconds) {
		const fastest = MAX_SPEED[mode] * size.rider * (1 - SLOPE * slope);
		const wanted = clamp((goal() - position) * FOLLOWING, -fastest, fastest);
		speed += (wanted - speed) * (1 - Math.exp(-AGILITY * seconds));
		position += speed * seconds;
	}

	function ride(time) {
		frame = null;
		const seconds = clamp(time - last, 0, 50) / 1000;
		last = time;
		if (wind && mode === "WIDE") {
			roll(time, seconds);
		} else {
			follow(seconds);
		}
		if (Math.abs(speed) > TURNING_SPEED && Math.sign(speed) !== way) {
			way = -way;
			crown.forgetSlope();
		}
		slope = place();
		crown.move(seconds, slope, Math.abs(speed) / size.rider);
		updateCloud();
		if (Math.abs(speed) > 1) {
			calmSince = time;
		}
		if (time - calmSince < CALM * 1000) {
			frame = requestAnimationFrame(ride);
		}
	}

	/** Needs no time as long as nothing is scrolled. */
	function wake() {
		if (frame === null) {
			last = performance.now();
			calmSince = last;
			frame = requestAnimationFrame(ride);
		}
	}

	/** Who wants less motion sees the heart at the start of the line. */
	function update() {
		if (!calm.matches) {
			wake();
		}
	}

	function arrange() {
		const part = position === null ? null : position / size.width;
		chooseMode();
		measure();
		position = part === null ? (calm.matches ? MARGIN * size.rider : goal()) : part * size.width;
		place();
		updateCloud();
		update();
	}

	arrange();
	// fonts change the height of the texts
	document.fonts.ready.then(arrange);
	addEventListener("resize", arrange);
	calm.addEventListener("change", arrange);
	addEventListener("scroll", update, { passive: true });
	stations.addEventListener("scroll", update, { passive: true });
	// fingers and pens have no cursor that could become a cloud
	addEventListener("pointermove", (event) => {
		mouse = event.pointerType === "mouse" && !event.target.closest?.("a, button") ? { x: event.clientX, y: event.clientY } : null;
		updateCloud();
	}, { passive: true });
	document.documentElement.addEventListener("pointerleave", () => {
		mouse = null;
		updateCloud();
	});
	addEventListener("mousedown", (event) => {
		if (aim && event.button === 0) {
			// several clicks would select the text below
			event.preventDefault();
			blow();
		}
	});
}

setupStations(document.querySelector("#journey"));
