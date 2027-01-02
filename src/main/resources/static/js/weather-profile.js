import { formatArrival, formatClock, formatDate, parseTime } from "./departure.js";
import { element } from "./dom.js";
import { formatKilometers } from "./format.js";
import { WIND_ARROW_WIDTH, WIND_ICON_SIZE, windIcon } from "./wind-icon.js";

/** The sides are those of the elevation profile, so that a place stays where it is when the view changes. */
const LEFT = 56;
const RIGHT = 16;
const LIGHT = { top: 2, height: 14 };
const WIND = { top: 20, height: 26 };
const RAIN_TOP = 54;
const AXIS = 20;
/** Of the icon for the wind, and between it and the text, in pixels. */
const WIND_ICON = { size: 18, gap: 5 };
/** To both sides of what is written in a stretch. */
const WIND_PADDING = 5;
const TICK_WIDTH = 84;
const MIN_BAR = 8;
/** Half of the width of the change between day and night, if there is no dusk. */
const NIGHT_EDGE = 12;
/** While there is nothing yet, the bars and their part of the height. */
const PLACEHOLDER = { bars: 24, height: 0.35 };
/** Between two bars, and of their upper corners, in pixels. */
const BAR = { gap: 3, radius: 3.5 };
/** Labels that would be closer to each other are left out. */
const SCALE_HEIGHT = 26;
/** Between two labels of the time, in minutes. */
const TICKS = [5, 10, 15, 30, 60, 120, 180];
/** In mm per hour, the height of the chart. */
const SCALES = [2, 5, 10, 20, 50, 100];
const WINDS = { HEAD: "Gegenwind", TAIL: "Rückenwind", LEFT: "Seitenwind", RIGHT: "Seitenwind", CALM: "Wenig Wind" };
/** How the wind feels for the rider, as a word. */
const nameWind = (effect) => WINDS[effect];
const SIDES = { LEFT: " von links", RIGHT: " von rechts" };
const LIGHTS = { DAY: "Hell", DUSK: "Dämmerung, Licht an", DARK: "Dunkel, Licht an" };
const MINUTE = 60_000;

const decimal = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 1 });
const whole = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 0 });

function svg(name, attributes = {}, text = "") {
	const result = document.createElementNS("http://www.w3.org/2000/svg", name);
	Object.entries(attributes).forEach(([key, value]) => result.setAttribute(key, value));
	result.textContent = text;
	return result;
}

/** Of a day of the ride, in the numbers of `parseTime`. */
function timeAt(day, meters) {
	const [start, end] = [parseTime(day.start), parseTime(day.end)];
	return start + ((end - start) * (meters - day.from)) / (day.to - day.from || 1);
}

/** What the rider finds at this distance from the start, as texts. */
function describeAt({ course, wind, days, levels }, meters, dayNumber) {
	const day = days.find(({ number }) => number === dayNumber);
	const parts = course.filter((part) => part.day === dayNumber);
	const part = parts.find(({ to }) => meters <= to) ?? parts.at(-1);
	const { weather } = part;
	// the same word as on the map and in the chart, also in a short curve
	const stretch = wind.find(({ day: number, from, to }) => number === dayNumber && from <= (part.from + part.to) / 2 && to >= (part.from + part.to) / 2);
	const time = timeAt(day, meters);
	const result = { time: `${formatArrival(time, day.start)} Uhr`, distance: formatKilometers(meters), light: LIGHTS[part.light], rain: null, wind: null };
	if (weather) {
		const amount = `${decimal.format(weather.rain)} mm/h`;
		result.rain = weather.rain >= levels.jacket ? `Regenjacke, ${amount}` : weather.rain >= levels.light ? `Leichter Regen, ${amount}` : "Trocken";
		if (weather.thunderstorm) {
			result.rain = `Gewitter, ${amount}`;
		}
		result.wind = `${nameWind(stretch.effect)}${SIDES[stretch.effect] ?? ""}, Böen ${whole.format(weather.gusts)}`;
	}
	return result;
}

/** The sections of a day one after the other, as long as they have the same value. */
function runs(parts, valueOf) {
	const result = [];
	for (const part of parts) {
		const value = valueOf(part);
		const last = result.at(-1);
		if (last && last.value === value) {
			last.to = part.to;
		} else {
			result.push({ value, from: part.from, to: part.to });
		}
	}
	return result;
}

/**
 * Light, wind and rain at the time when the rider is there. A slider lies on top of it, so that the keyboard works as well.
 * `onMove` receives the distance from the start.
 */
export function createWeatherProfile(onMove) {
	const container = document.querySelector("#weather-chart");
	const slider = element("input", "weather-profile__slider");
	slider.type = "range";
	slider.step = "100";
	slider.setAttribute("aria-label", "Zeitpunkt der Fahrt");
	let model = null;
	let isWaiting = false;
	let meters = 0;
	let cursor = null;

	const measure = document.createElement("canvas").getContext("2d");

	const currentDay = () => model.advice.days.find(({ number }) => number === model.day);

	function createX(day) {
		const right = container.clientWidth - RIGHT;
		return (value) => LEFT + ((value - day.from) / (day.to - day.from || 1)) * (right - LEFT);
	}

	function moveCursor() {
		const day = currentDay();
		cursor?.setAttribute("transform", `translate(${createX(day)(meters)} 0)`);
		const { time, distance, rain, wind, light } = describeAt(model.advice, meters, model.day);
		slider.value = meters;
		slider.setAttribute("aria-valuetext", `${time} bei ${distance}, ${[rain, wind, light].filter(Boolean).join(", ")}`);
	}

	function light(chart, day, parts, x) {
		const sun = model.advice.sun.filter((change) => change.day === day.number);
		const gradient = svg("linearGradient", { id: "weather-light" });
		parts.forEach((part) => gradient.append(svg("stop", {
			offset: (((part.from + part.to) / 2 - day.from) / (day.to - day.from || 1)).toFixed(4), class: `weather-profile__light--${part.light.toLowerCase()}`,
		})));
		const defs = svg("defs");
		defs.append(gradient);
		chart.append(defs, svg("rect", { x: LEFT, y: LIGHT.top, width: x(day.to) - LEFT, height: LIGHT.height, rx: 3, fill: "url(#weather-light)" }));
		night(chart, day, parts, x);
		if (sun.length === 0) {
			const isDay = parts[0]?.light === "DAY";
			chart.append(svg("text", { x: LEFT + 8, y: 13, class: "weather-profile__sun" }, isDay ? "hell" : "dunkel"));
		}
		for (const { sunrise, meters: at, time } of sun) {
			// it belongs to the bright side, unless there is no room
			const name = `${sunrise ? "Sonnenaufgang" : "Sonnenuntergang"} ${formatClock(time)}`;
			const room = sunrise ? x(day.to) - x(at) : x(at) - LEFT;
			const onBrightSide = room > 150;
			const after = sunrise === onBrightSide;
			chart.append(svg("text", {
				x: x(at) + (after ? 6 : -6), y: 13, "text-anchor": after ? "start" : "end",
				class: "weather-profile__sun",
			}, name));
		}
	}

	/** Behind the rain, as high as it is dark: it rises during dusk and falls during dawn. */
	function night(chart, day, parts, x) {
		const top = WIND.top + WIND.height + 2;
		const bottom = container.clientHeight - AXIS;
		const levels = { DAY: 0, DARK: 1 };
		const all = runs(parts, (part) => part.light);
		if (all.every(({ value }) => value === "DAY")) {
			return;
		}
		const y = (level) => bottom - level * (bottom - top);
		const curve = (from, to, before, after) => {
			const middle = (from + to) / 2;
			return `L${from} ${y(before)}C${middle} ${y(before)} ${middle} ${y(after)} ${to} ${y(after)}`;
		};
		let path = `M${x(all[0].from)} ${bottom}`;
		all.forEach(({ value, from, to }, index) => {
			const before = levels[all[index - 1]?.value];
			const after = levels[all[index + 1]?.value];
			if (value === "DUSK") {
				// the ride may begin or end in it, then the other side is the opposite
				path += curve(x(from), x(to), before ?? (after === undefined ? 1 : 1 - after), after ?? (before === undefined ? 1 : 1 - before));
			} else if (before !== undefined) {
				// the sections are too long to have any dusk between them
				path += curve(x(from) - NIGHT_EDGE, x(from) + NIGHT_EDGE, before, levels[value]);
			} else {
				path += `L${x(from)} ${y(levels[value])}`;
			}
			if (value !== "DUSK" && after === undefined) {
				path += `L${x(to)} ${y(levels[value])}`;
			}
		});
		chart.append(svg("path", { class: "weather-profile__night", d: `${path}L${x(day.to)} ${bottom}z` }));
	}

	function wind(chart, day, x) {
		measure.font = `600 13px ${getComputedStyle(container).fontFamily}`;
		for (const { from, to, effect, gusts } of model.advice.wind.filter((stretch) => stretch.day === day.number)) {
			const strong = gusts >= model.advice.levels.gusts ? " weather-profile__wind--strong" : "";
			const width = x(to) - x(from);
			chart.append(svg("rect", { class: `weather-profile__wind${strong}`, x: x(from) + 1, y: WIND.top, width: Math.max(width - 2, 1), height: WIND.height, rx: 4 }));
			// without the word, and then without the icon, if there is not enough room
			const icon = windIcon(effect);
			const number = whole.format(gusts);
			const choices = [[icon, `${nameWind(effect)} ${number}`], [icon, number], [null, number]].map(([shown, text]) =>
				({ shown, text, wide: measure.measureText(text).width, before: shown ? WIND_ICON.size + WIND_ICON.gap : 0 }));
			const choice = choices.find(({ wide, before }) => before + wide + 2 * WIND_PADDING <= width);
			if (!choice) {
				continue;
			}
			const left = x(from) + (width - choice.before - choice.wide) / 2;
			const content = svg("g", { class: `weather-profile__wind-name${strong && " weather-profile__wind-name--strong"}` });
			if (choice.shown) {
				const drawing = svg("g", { transform: `translate(${left} ${WIND.top + (WIND.height - WIND_ICON.size) / 2}) scale(${WIND_ICON.size / WIND_ICON_SIZE})` });
				drawing.append(svg("path", { d: choice.shown.rider }), svg("path", { class: "weather-profile__wind-arrow", d: choice.shown.arrow, "stroke-width": WIND_ARROW_WIDTH }));
				content.append(drawing);
			}
			content.append(svg("text", { x: left + choice.before, y: WIND.top + 17.5 }, choice.text));
			chart.append(content);
		}
	}

	function rain(chart, day, parts, x, bottom) {
		const known = parts.filter(({ weather }) => weather);
		const max = known.reduce((high, { weather }) => Math.max(high, weather.rain), 0);
		const scale = SCALES.find((value) => value >= max) ?? max;
		const y = (value) => bottom - (value / scale) * (bottom - RAIN_TOP);
		const { jacket } = model.advice.levels;
		// several sections share a bar if it would be too narrow
		const size = Math.max(1, Math.ceil(MIN_BAR / ((x(day.to) - LEFT) / parts.length)));
		for (let index = 0; index < parts.length; index += size) {
			const group = parts.slice(index, index + size);
			const amount = group.reduce((high, { weather }) => Math.max(high, weather?.rain ?? 0), 0);
			if (amount > 0) {
				const left = x(group[0].from);
				const width = Math.max(x(group.at(-1).to) - left - BAR.gap, 1);
				const height = bottom - y(amount);
				const radius = Math.min(BAR.radius, height, width / 2);
				chart.append(svg("path", {
					class: `weather-profile__rain${amount >= jacket ? " weather-profile__rain--jacket" : ""}`,
					d: `M${left + BAR.gap / 2} ${bottom}v${radius - height}q0 ${-radius} ${radius} ${-radius}h${width - 2 * radius}q${radius} 0 ${radius} ${radius}V${bottom}z`,
				}));
			}
		}
		// above the bars, so that they can be read
		for (const value of [scale / 2, scale].filter((other) => Math.abs(y(other) - y(jacket)) >= SCALE_HEIGHT)) {
			chart.append(svg("path", { class: "weather-profile__grid", d: `M${LEFT} ${y(value)}H${x(day.to)}` }),
				svg("text", { class: "weather-profile__scale", x: LEFT + 4, y: y(value) + 11 }, `${decimal.format(value)} mm/h`));
		}
		if (known.length > 0) {
			const line = y(jacket);
			chart.append(svg("path", { class: "weather-profile__jacket", d: `M${LEFT} ${line}H${x(day.to)}` }),
				svg("text", { class: "weather-profile__jacket-name", x: LEFT + 4, y: line - 5 }, `ab hier Regenjacke, ${decimal.format(jacket)} mm/h`));
		}
		if (known.length === 0) {
			chart.append(svg("text", { class: "weather-profile__scale", x: (LEFT + x(day.to)) / 2, y: (RAIN_TOP + bottom) / 2 + 4, "text-anchor": "middle" }, "Keine Vorhersage"));
		}
	}

	function axis(chart, day, x, bottom) {
		chart.append(svg("path", { class: "weather-profile__axis", d: `M${LEFT} ${bottom}H${x(day.to)}` }));
		const [start, end] = [parseTime(day.start), parseTime(day.end)];
		const position = (time) => x(day.from + ((day.to - day.from) * (time - start)) / (end - start || 1));
		const pixels = (x(day.to) - LEFT) / ((end - start) / MINUTE || 1);
		const step = (TICKS.find((minutes) => minutes * pixels >= TICK_WIDTH) ?? TICKS.at(-1)) * MINUTE;
		for (let time = Math.ceil(start / step) * step; time <= end; time += step) {
			chart.append(svg("text", { class: "weather-profile__time", x: Math.min(position(time), x(day.to) - 14), y: bottom + 16, "text-anchor": "middle" }, formatClock(time)));
		}
		for (const { meters: at, symbol } of model.stops) {
			if (symbol && at >= day.from - 1 && at <= day.to + 1) {
				chart.append(svg("circle", { class: "weather-profile__stop", cx: x(at), cy: bottom, r: 8 }),
					svg("text", { class: "weather-profile__stop-name", x: x(at), y: bottom + 4, "text-anchor": "middle" }, symbol));
			}
		}
	}

	/** Without the slider there is nothing to move. */
	function draw(chart) {
		container.querySelector("svg")?.remove();
		container.prepend(chart);
		slider.hidden = !model;
	}

	function createChart(bottom) {
		const [width, height] = [container.clientWidth, container.clientHeight];
		// the slider tells everything in it
		const chart = svg("svg", { class: "weather-profile__drawing", width, height, viewBox: `0 0 ${width} ${height}`, "aria-hidden": "true" });
		[["Licht", 13], ["Wind", WIND.top + 17.5], ["Regen", (RAIN_TOP + bottom) / 2 + 4]].forEach(([name, y]) =>
			chart.append(svg("text", { class: "weather-profile__name", x: LEFT - 8, y, "text-anchor": "end" }, name)));
		return chart;
	}

	/** Gray areas where the weather will be. */
	function renderPlaceholders() {
		const bottom = container.clientHeight - AXIS;
		const width = container.clientWidth - RIGHT - LEFT;
		const chart = createChart(bottom);
		const areas = svg("g", { class: "weather-profile__placeholders" });
		for (const { top, height } of [LIGHT, WIND]) {
			areas.append(svg("rect", { x: LEFT, y: top, width, height, rx: 4 }));
		}
		const height = (bottom - RAIN_TOP) * PLACEHOLDER.height;
		for (let index = 0; index < PLACEHOLDER.bars; index++) {
			areas.append(svg("rect", {
				x: LEFT + (index * width) / PLACEHOLDER.bars + BAR.gap / 2, y: bottom - height, width: Math.max(width / PLACEHOLDER.bars - BAR.gap, 1), height, rx: BAR.radius,
			}));
		}
		chart.append(areas, svg("path", { class: "weather-profile__axis", d: `M${LEFT} ${bottom}h${width}` }));
		draw(chart);
	}

	function render() {
		if (isWaiting && container.clientWidth > 0) {
			renderPlaceholders();
			return;
		}
		if (!model || container.clientWidth === 0) {
			return;
		}
		const day = currentDay();
		const parts = model.advice.course.filter((part) => part.day === model.day);
		const x = createX(day);
		const bottom = container.clientHeight - AXIS;
		const isTrip = model.advice.days.length > 1;
		const chart = createChart(bottom);
		light(chart, day, parts, x);
		wind(chart, day, x);
		rain(chart, day, parts, x, bottom);
		axis(chart, day, x, bottom);
		cursor = svg("g", { class: "weather-profile__cursor" });
		cursor.append(svg("path", { d: `M0 0V${bottom}` }), svg("circle", { cy: RAIN_TOP, r: 6 }));
		chart.append(cursor);
		draw(chart);
		slider.min = Math.ceil(day.from);
		slider.max = Math.floor(day.to);
		slider.setAttribute("aria-label", isTrip ? `Zeitpunkt der Fahrt, Tag ${day.number}, ${formatDate(day.start)}` : "Zeitpunkt der Fahrt");
		moveCursor();
	}

	slider.addEventListener("input", () => onMove(slider.valueAsNumber));
	container.append(slider);
	new ResizeObserver(render).observe(container);

	return {
		/** Shows a day of the advice. The stops have their distance from the start in `meters` and a `symbol`. */
		show(newModel, newMeters) {
			isWaiting = false;
			model = newModel;
			meters = newMeters;
			render();
		},
		/** Until there is something to show for the first time. */
		showPlaceholders() {
			isWaiting = true;
			model = null;
			render();
		},
		move(newMeters) {
			meters = newMeters;
			if (model) {
				moveCursor();
			}
		},
	};
}
