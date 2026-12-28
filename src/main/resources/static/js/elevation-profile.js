import { indexAt } from "./line.js";
import { formatKilometers, formatKilometersShort, formatMeters } from "./format.js";

const MARGIN = { top: 26, right: 16, bottom: 22, left: 56 };
/** Pins of places closer to each other than this would cover each other, in pixels. */
const PIN_WIDTH = 20;

function svg(name, attributes = {}, text) {
	const element = document.createElementNS("http://www.w3.org/2000/svg", name);
	Object.entries(attributes).forEach(([key, value]) => element.setAttribute(key, value));
	if (text !== undefined) {
		element.textContent = text;
	}
	return element;
}

/** A round step that divides the range into at most `count` parts. */
function niceStep(range, count) {
	const raw = range / count;
	const power = 10 ** Math.floor(Math.log10(raw));
	return [1, 2, 5, 10].map((factor) => factor * power).find((step) => step >= raw);
}

/**
 * Elevation along the route. Pointer or arrow keys move a crosshair,
 * `onHover` receives the index of the coordinate, or null.
 * `onHoverPoi` receives the id of the place whose pin is below the pointer, or null, and `onSelectPoi` that of a clicked one.
 */
export function createElevationProfile(container, { onHover, onHoverPoi, onSelectPoi }) {
	let coordinates = [];
	let distances = [];
	let active = null;
	let climbs = [];
	let pauses = [];
	let emphasized = [];
	let pois = [];
	/** Places the route leads to. */
	let stops = [];
	/** The ids of the emphasized pois. */
	let highlightedPois = [];
	/** Moves the crosshair to the index of a coordinate, or hides it. */
	let moveCrosshair = () => {};

	/** The text next to the crosshair tells the elevation, unless another one is given. */
	function select(index, crosshair, readout, x, text) {
		active = index;
		crosshair.toggleAttribute("hidden", index === null);
		readout.hidden = index === null;
		if (index === null) {
			return;
		}
		const position = x(distances[index]);
		crosshair.setAttribute("x1", position);
		crosshair.setAttribute("x2", position);
		readout.textContent = text ?? `${formatMeters(coordinates[index][2])} bei ${formatKilometers(distances[index])}`;
		readout.style.left = `${Math.min(Math.max(position - readout.offsetWidth / 2, 0), container.clientWidth - readout.offsetWidth)}px`;
	}

	function highlightPins() {
		container.querySelectorAll(".profile__poi").forEach((pin) =>
			pin.classList.toggle("profile__poi--highlighted", highlightedPois.includes(pin.dataset.id)));
	}

	/** A pin on the line for each place. Where there is no space for its icon it is only a dot, those of the route come first. */
	function createPins(x, y) {
		const taken = [];
		return [...stops, ...pois].filter(({ distanceFromStart }) => distanceFromStart <= distances.at(-1))
			.map(({ id, icon, label, remembered, isNumber, distanceFromStart }) => {
				const left = x(distanceFromStart);
				const isDot = taken.some((other) => Math.abs(other - left) < PIN_WIDTH);
				if (!isDot) {
					taken.push(left);
				}
				const text = `${label}${remembered ? ", vorgemerkt" : ""}, bei ${formatKilometers(distanceFromStart)}`;
				const index = indexAt(distances, distanceFromStart);
				const pin = document.createElement("button");
				pin.type = "button";
				pin.className = "profile__poi";
				pin.classList.toggle("profile__poi--dot", isDot);
				pin.classList.toggle("profile__poi--remembered", Boolean(remembered));
				pin.classList.toggle("profile__poi--stop", stops.some((stop) => stop.id === id));
				pin.classList.toggle("profile__poi--number", Boolean(isNumber));
				pin.dataset.id = id;
				pin.textContent = isDot ? "" : icon;
				pin.setAttribute("aria-label", text);
				// the list and the map can be used with the keyboard
				pin.tabIndex = -1;
				pin.style.left = `${left}px`;
				// not below the text at the top
				pin.style.top = `${Math.max(y(coordinates[index][2]), MARGIN.top + PIN_WIDTH / 2)}px`;
				pin.addEventListener("pointerenter", () => {
					moveCrosshair(index, text);
					onHoverPoi(id);
				});
				pin.addEventListener("pointerleave", () => {
					moveCrosshair(null);
					onHoverPoi(null);
				});
				pin.addEventListener("click", () => onSelectPoi(id));
				return pin;
			});
	}

	function render() {
		// the last route stays in the box while it fades out
		if (container.hidden) {
			return;
		}
		const hadFocus = container.contains(document.activeElement);
		container.replaceChildren();
		const width = container.clientWidth;
		const height = container.clientHeight;
		const total = distances.at(-1);
		const elevations = coordinates.map((coordinate) => coordinate[2]);
		const min = elevations.reduce((a, b) => Math.min(a, b));
		const max = elevations.reduce((a, b) => Math.max(a, b));
		// flat routes should look flat
		const range = Math.max(max - min, 50);
		const step = niceStep(range, 3);
		const low = Math.floor(min / step) * step;
		const high = Math.max(Math.ceil(max / step) * step, low + step);

		const right = width - MARGIN.right;
		const bottom = height - MARGIN.bottom;
		const x = (meters) => MARGIN.left + (meters / total) * (right - MARGIN.left);
		const y = (elevation) => bottom - ((elevation - low) / (high - low)) * (bottom - MARGIN.top);

		const chart = svg("svg", {
			class: "profile__chart",
			tabindex: "0",
			role: "img",
			"aria-label": `Höhenprofil: ${formatKilometers(total)}, tiefster Punkt ${formatMeters(min)}, höchster Punkt ${formatMeters(max)}. Pfeiltasten zeigen einzelne Stellen.`,
		});

		for (let elevation = low; elevation <= high; elevation += step) {
			chart.append(
				svg("line", { class: "profile__grid", x1: MARGIN.left, x2: right, y1: y(elevation), y2: y(elevation) }),
				svg("text", { class: "profile__label", x: MARGIN.left - 8, y: y(elevation) + 4, "text-anchor": "end" }, formatMeters(elevation)),
			);
		}
		const distanceStep = Math.max(niceStep(total, Math.max(4, Math.floor(width / 120))), 100);
		for (let meters = distanceStep; meters <= total; meters += distanceStep) {
			chart.append(svg("text", { class: "profile__label", x: x(meters), y: height - 6, "text-anchor": "middle" }, formatKilometersShort(meters)));
		}

		const band = ({ from, to }, name) =>
			svg("rect", { class: name, x: x(from), y: MARGIN.top, width: Math.max(x(to) - x(from), 2), height: bottom - MARGIN.top });
		chart.append(...climbs.map((climb) => band(climb, "profile__climb")));
		chart.append(...emphasized.filter(({ at }) => at === undefined).map((section) => band(section, "profile__emphasis")));

		// more points than pixels are not visible
		const every = Math.max(1, Math.floor(coordinates.length / (width * 2)));
		const points = [];
		for (let i = 0; i < coordinates.length; i += every) {
			points.push(`${x(distances[i]).toFixed(1)},${y(elevations[i]).toFixed(1)}`);
		}
		points.push(`${x(total).toFixed(1)},${y(elevations.at(-1)).toFixed(1)}`);
		const path = `M${points.join("L")}`;
		chart.append(
			svg("path", { class: "profile__area", d: `${path}L${right},${bottom}L${MARGIN.left},${bottom}Z` }),
			svg("path", { class: "profile__line", d: path }),
		);

		pauses.forEach((at) => {
			const name = emphasized.some((place) => place.at === at) ? "profile__pause profile__pause--emphasized" : "profile__pause";
			chart.append(svg("line", { class: name, x1: x(at), x2: x(at), y1: MARGIN.top, y2: bottom }));
		});

		const crosshair = svg("line", { class: "profile__crosshair", y1: MARGIN.top, y2: bottom, hidden: "" });
		chart.append(crosshair);
		const readout = document.createElement("div");
		readout.className = "profile__readout";
		readout.hidden = true;
		readout.setAttribute("aria-live", "polite");
		container.append(chart, ...createPins(x, y), readout);
		highlightPins();

		moveCrosshair = (index, text) => select(index, crosshair, readout, x, text);
		const show = (index) => {
			moveCrosshair(index);
			onHover(index);
		};
		chart.addEventListener("pointermove", (event) => {
			const position = event.clientX - chart.getBoundingClientRect().left;
			const meters = ((position - MARGIN.left) / (right - MARGIN.left)) * total;
			show(indexAt(distances, Math.min(Math.max(meters, 0), total)));
		});
		chart.addEventListener("pointerleave", () => show(null));
		chart.addEventListener("blur", () => show(null));
		chart.addEventListener("keydown", (event) => {
			const direction = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
			if (direction) {
				event.preventDefault();
				const current = active === null ? 0 : distances[active] + (direction * total) / 100;
				show(indexAt(distances, Math.min(Math.max(current, 0), total)));
			}
		});
		if (hadFocus) {
			chart.focus();
		}
	}

	new ResizeObserver(render).observe(container);

	return {
		/** Hidden if there is no route, or if an imported file contains no elevation. */
		update(newCoordinates, newDistances) {
			coordinates = newCoordinates;
			distances = newDistances;
			active = null;
			climbs = [];
			pauses = [];
			stops = [];
			emphasized = [];
			onHover(null);
			container.hidden =
				coordinates.length < 2 || distances.at(-1) === 0 || coordinates.some((coordinate) => coordinate.length < 3);
			container.inert = container.hidden;
			render();
		},
		/** Moves the crosshair to a distance from the start, or hides it with null. `onHover` is not called. */
		show(meters) {
			if (!container.hidden) {
				moveCrosshair(meters === null ? null : indexAt(distances, meters));
			}
		},
		/** Marks climbs, with the distances `from` and `to`, and pauses, by their distance. */
		setPlaces(newClimbs, newPauses) {
			climbs = newClimbs;
			pauses = newPauses;
			render();
		},
		/**
		 * Shows places next to the route by their `distanceFromStart`, with `icon` and `label`, and whether they are
		 * `remembered`. They stay when the route is updated.
		 */
		setPois(newPois) {
			if (pois.length > 0 || newPois.length > 0) {
				pois = newPois;
				render();
			}
		},
		/** Shows places the route leads to, like those next to it. `isNumber` tells that the icon is only a number. They are removed when the route is updated. */
		setStops(newStops) {
			if (stops.length > 0 || newStops.length > 0) {
				stops = newStops;
				render();
			}
		},
		highlightPois(ids) {
			highlightedPois = ids;
			highlightPins();
		},
		/** Points out sections with `from` and `to`, and pauses `at` a distance. An empty list stops that. */
		emphasize(places) {
			emphasized = places;
			render();
		},
	};
}
