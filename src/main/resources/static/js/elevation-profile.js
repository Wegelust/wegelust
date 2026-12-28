import { indexAt } from "./line.js";
import { formatKilometers, formatKilometersShort, formatMeters } from "./format.js";

const MARGIN = { top: 26, right: 16, bottom: 22, left: 56 };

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
 */
export function createElevationProfile(container, onHover) {
	let coordinates = [];
	let distances = [];
	let active = null;
	let climbs = [];
	let pauses = [];
	let emphasized = [];
	/** Moves the crosshair to the index of a coordinate, or hides it. */
	let moveCrosshair = () => {};

	function select(index, crosshair, readout, x) {
		active = index;
		crosshair.toggleAttribute("hidden", index === null);
		readout.hidden = index === null;
		if (index === null) {
			return;
		}
		const position = x(distances[index]);
		crosshair.setAttribute("x1", position);
		crosshair.setAttribute("x2", position);
		readout.textContent = `${formatMeters(coordinates[index][2])} bei ${formatKilometers(distances[index])}`;
		readout.style.left = `${Math.min(Math.max(position - readout.offsetWidth / 2, 0), container.clientWidth - readout.offsetWidth)}px`;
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
		container.append(chart, readout);

		moveCrosshair = (index) => select(index, crosshair, readout, x);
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
		/** Points out sections with `from` and `to`, and pauses `at` a distance. An empty list stops that. */
		emphasize(places) {
			emphasized = places;
			render();
		},
	};
}
