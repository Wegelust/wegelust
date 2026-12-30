import { indexAt } from "./line.js";
import { formatKilometers, formatKilometersShort, formatMeters } from "./format.js";
import { surfaceNameAt, trailNameAt } from "./surfaces.js";

const MARGIN = { top: 26, right: 16, bottom: 22, left: 56 };
/** More space at the top for the names of the days, and the lodgings between them. */
const DAYS_TOP = 48;
const DAY_NAME = 16;
const NIGHT = 32;
/** The bands with the surfaces and the trails, between the elevation and the distances. */
const BAND = { gap: 3, height: 7 };
/** A day needs this width to be named, in pixels. */
const MIN_DAY_WIDTH = 40;
/** Pins of places closer to each other than this would cover each other, in pixels. */
const PIN_WIDTH = 20;
/** Less than this is a click, in pixels. */
const DRAG_THRESHOLD = 4;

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
 * `onDragNight` receives the id of a night and the distance it is dragged to, and returns where it would end up: its
 * `distanceFromStart` with a `text`, or null. `onMoveNight` receives the id when it is dropped there, or the direction of an
 * arrow key.
 * `onHoverPoi` receives the id of the place whose pin is below the pointer, or null, and `onSelectPoi` that of a clicked one.
 */
export function createElevationProfile(container, { onHover, onHoverPoi, onSelectPoi, onDragNight, onMoveNight }) {
	let coordinates = [];
	let distances = [];
	let active = null;
	let climbs = [];
	let pauses = [];
	let emphasized = [];
	let pois = [];
	/** Places the route leads to. */
	let stops = [];
	/** The days of a trip, the nights between them are stops. */
	let days = [];
	/** What the ways are made of, empty if that is not known. */
	let surfaces = [];
	let highlightedSurface = null;
	/** How difficult the trails are, empty if there are none or if that does not matter. */
	let trails = [];
	let highlightedTrail = null;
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
		readout.textContent = text ?? [`${formatMeters(coordinates[index][2])} bei ${formatKilometers(distances[index])}`,
			surfaceNameAt(surfaces, distances[index]), trailNameAt(trails, distances[index])].filter(Boolean).join(" · ");
		readout.style.left = `${Math.min(Math.max(position - readout.offsetWidth / 2, 0), container.clientWidth - readout.offsetWidth)}px`;
	}

	function highlightPins() {
		container.querySelectorAll(".profile__poi").forEach((pin) =>
			pin.classList.toggle("profile__poi--highlighted", highlightedPois.includes(pin.dataset.id)));
	}

	function highlightBand() {
		container.querySelectorAll(".profile__surface").forEach(({ classList, dataset }) =>
			classList.toggle("profile__surface--faded", dataset.trail
				? highlightedTrail !== null && dataset.trail !== highlightedTrail
				: highlightedSurface !== null && dataset.surface !== highlightedSurface));
	}

	/** One path for each surface or difficulty, because long routes have thousands of sections. */
	function createBand(band, property, x, top) {
		const paths = Map.groupBy(band, (section) => section[property]);
		return [...paths].map(([value, sections]) => svg("path", {
			class: "profile__surface", [`data-${property}`]: value,
			d: sections.map(({ fromMeters, toMeters }) =>
				`M${x(fromMeters).toFixed(2)},${top}H${x(Math.min(toMeters, distances.at(-1))).toFixed(2)}v${BAND.height}H${x(fromMeters).toFixed(2)}Z`).join(""),
		}));
	}

	/** A pin on the line for each place. Where there is no space for its icon it is only a dot, those of the route come first. */
	function createPins(x, y, top, toMeters) {
		const taken = [];
		/** Alternatives are often next to the place they replace, then they are above or below it. */
		const moved = [];
		const nights = stops.filter(({ night }) => night);
		return [...nights, ...stops.filter(({ night }) => !night), ...pois].filter(({ distanceFromStart }) => distanceFromStart <= distances.at(-1))
			.map(({ id, icon, label, remembered, isNumber, isAlternative, night, movable, distanceFromStart }) => {
				const left = x(distanceFromStart);
				const isClose = (other) => Math.abs(other - left) < PIN_WIDTH;
				const isMoved = Boolean(isAlternative) && taken.some(isClose) && !moved.some(isClose);
				const isDot = !night && !isMoved && taken.some(isClose);
				if (!isDot && !night) {
					(isMoved ? moved : taken).push(left);
				}
				const text = `${label}${remembered ? ", vorgemerkt" : ""}, bei ${formatKilometers(distanceFromStart)}`;
				const index = indexAt(distances, distanceFromStart);
				const pin = document.createElement("button");
				pin.type = "button";
				pin.className = "profile__poi";
				pin.classList.toggle("profile__poi--dot", isDot);
				pin.classList.toggle("profile__poi--remembered", Boolean(remembered));
				pin.classList.toggle("profile__poi--stop", !isAlternative && stops.some((stop) => stop.id === id));
				pin.classList.toggle("profile__poi--number", Boolean(isNumber));
				pin.classList.toggle("profile__poi--night", Boolean(night));
				pin.dataset.id = id;
				pin.textContent = isDot ? "" : icon;
				pin.setAttribute("aria-label", text);
				// the list and the map can be used with the keyboard
				pin.tabIndex = -1;
				pin.style.left = `${left}px`;
				// not below the text at the top
				const highest = top + PIN_WIDTH / 2;
				const onLine = Math.max(y(coordinates[index][2]), highest);
				const next = onLine - PIN_WIDTH < highest ? onLine + PIN_WIDTH : onLine - PIN_WIDTH;
				pin.style.top = `${night ? NIGHT : isMoved ? next : onLine}px`;
				pin.addEventListener("pointerenter", () => {
					moveCrosshair(index, text);
					onHoverPoi(id);
				});
				pin.addEventListener("pointerleave", () => {
					moveCrosshair(null);
					onHoverPoi(null);
				});
				if (movable) {
					makeDraggable(pin, id, toMeters, x);
				}
				pin.addEventListener("click", () => onSelectPoi(id));
				return pin;
			});
	}

	/** The night follows the pointer to the lodging next to it. */
	function makeDraggable(pin, id, toMeters, x) {
		const moveTo = (meters) => {
			pin.style.left = `${x(meters)}px`;
			const line = container.querySelector(`.profile__night[data-id="${id}"]`);
			line.setAttribute("x1", x(meters));
			line.setAttribute("x2", x(meters));
		};
		pin.classList.add("profile__poi--movable");
		pin.tabIndex = 0;
		pin.addEventListener("keydown", (event) => {
			const direction = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
			if (direction) {
				event.preventDefault();
				onMoveNight(id, direction);
			}
		});
		pin.addEventListener("pointerdown", (event) => {
			if (event.button !== 0 || !event.isPrimary) {
				return;
			}
			const listeners = new AbortController();
			const { signal } = listeners;
			const { distanceFromStart } = stops.find((stop) => stop.id === id);
			let target = null;
			let dragging = false;
			const finish = (moved) => {
				listeners.abort();
				if (!dragging) {
					return;
				}
				// the end of a drag is not a click
				pin.addEventListener("click", (click) => click.stopImmediatePropagation(), { capture: true, once: true });
				moveCrosshair(null);
				if (moved && target) {
					onMoveNight(id);
				} else {
					onDragNight(id, null);
					moveTo(distanceFromStart);
				}
			};
			pin.setPointerCapture(event.pointerId);
			pin.addEventListener("pointermove", (move) => {
				if (!dragging && Math.abs(move.clientX - event.clientX) < DRAG_THRESHOLD) {
					return;
				}
				dragging = true;
				target = onDragNight(id, toMeters(move.clientX));
				moveTo(target?.distanceFromStart ?? distanceFromStart);
				moveCrosshair(indexAt(distances, target?.distanceFromStart ?? distanceFromStart), target?.text ?? "Hier gibt es keine Übernachtung");
			}, { signal });
			pin.addEventListener("pointerup", () => finish(true), { signal });
			pin.addEventListener("pointercancel", () => finish(false), { signal });
			window.addEventListener("keydown", (key) => key.key === "Escape" && finish(false), { signal });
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
		const top = days.length > 0 ? DAYS_TOP : MARGIN.top;
		const bands = [[surfaces, "surface"], [trails, "trail"]].filter(([sections]) => sections.length > 0);
		const bottom = height - MARGIN.bottom - bands.length * (BAND.gap + BAND.height);
		const x = (meters) => MARGIN.left + (meters / total) * (right - MARGIN.left);
		const y = (elevation) => bottom - ((elevation - low) / (high - low)) * (bottom - top);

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

		bands.forEach(([sections, property], index) =>
			chart.append(...createBand(sections, property, x, bottom + BAND.gap + index * (BAND.gap + BAND.height))));
		const band = ({ from, to }, name) =>
			svg("rect", { class: name, x: x(from), y: top, width: Math.max(x(to) - x(from), 2), height: bottom - top });
		chart.append(...climbs.map((climb) => band(climb, "profile__climb")));
		chart.append(...emphasized.filter(({ at }) => at === undefined).map((section) => band(section, "profile__emphasis")));

		// more points than pixels are not visible
		const every = Math.max(1, Math.floor(coordinates.length / (width * 2)));
		const pointAt = (index) => `${x(distances[index]).toFixed(1)},${y(elevations[index]).toFixed(1)}`;
		/** The line between two coordinates with the area below it. */
		function section(start, end, style = "", faded = false) {
			const points = [];
			for (let i = start; i < end; i += every) {
				points.push(pointAt(i));
			}
			points.push(pointAt(end));
			const path = `M${points.join("L")}`;
			const group = svg("g", { class: `profile__section${faded ? " profile__section--faded" : ""}`, style });
			group.append(
				svg("path", { class: "profile__area", d: `${path}L${x(distances[end])},${bottom}L${x(distances[start])},${bottom}Z` }),
				svg("path", { class: "profile__line", d: path }),
			);
			return group;
		}
		if (days.length === 0) {
			chart.append(section(0, coordinates.length - 1));
		}
		for (const { from, to, name, color, faded } of days) {
			chart.append(section(indexAt(distances, from), indexAt(distances, to), `--section-color: ${color}`, faded));
			if (x(to) - x(from) > MIN_DAY_WIDTH) {
				chart.append(svg("text", {
					class: `profile__day${faded ? " profile__day--faded" : ""}`, x: (x(from) + x(to)) / 2, y: DAY_NAME, "text-anchor": "middle",
				}, name));
			}
		}
		stops.filter(({ night }) => night).forEach(({ id, distanceFromStart }) => chart.append(svg("line", {
			class: "profile__night", "data-id": id, x1: x(distanceFromStart), x2: x(distanceFromStart), y1: NIGHT, y2: bottom,
		})));

		pauses.forEach((at) => {
			const name = emphasized.some((place) => place.at === at) ? "profile__pause profile__pause--emphasized" : "profile__pause";
			chart.append(svg("line", { class: name, x1: x(at), x2: x(at), y1: top, y2: bottom }));
		});

		const toMeters = (clientX) => {
			const position = clientX - chart.getBoundingClientRect().left;
			return Math.min(Math.max(((position - MARGIN.left) / (right - MARGIN.left)) * total, 0), total);
		};
		const crosshair = svg("line", { class: "profile__crosshair", y1: top, y2: bottom, hidden: "" });
		chart.append(crosshair);
		const readout = document.createElement("div");
		readout.className = "profile__readout";
		readout.hidden = true;
		readout.setAttribute("aria-live", "polite");
		container.append(chart, ...createPins(x, y, top, toMeters), readout);
		highlightPins();
		highlightBand();

		moveCrosshair = (index, text) => select(index, crosshair, readout, x, text);
		const show = (index) => {
			moveCrosshair(index);
			onHover(index);
		};
		chart.addEventListener("pointermove", (event) => {
			show(indexAt(distances, toMeters(event.clientX)));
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

	function useSurfaces(newSurfaces, newTrails) {
		surfaces = newSurfaces;
		trails = newTrails;
		container.classList.toggle("profile--trails", trails.length > 0);
		container.classList.toggle("profile--surfaces", surfaces.length > 0);
	}

	return {
		/**
		 * Hidden if there is no route, or if an imported file contains no elevation. The surfaces are sections with
		 * `fromMeters` and `toMeters`, or empty if they are not known. So are the trails.
		 */
		update(newCoordinates, newDistances, newSurfaces, newTrails) {
			coordinates = newCoordinates;
			distances = newDistances;
			useSurfaces(newSurfaces, newTrails);
			active = null;
			climbs = [];
			pauses = [];
			stops = [];
			days = [];
			emphasized = [];
			onHover(null);
			container.hidden =
				coordinates.length < 2 || distances.at(-1) === 0 || coordinates.some((coordinate) => coordinate.length < 3);
			container.inert = container.hidden;
			render();
		},
		/** Shows surfaces that have been found after the route was updated. */
		setSurfaces(newSurfaces, newTrails) {
			useSurfaces(newSurfaces, newTrails);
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
		/** Shows places the route leads to, like those next to it. `isNumber` tells that the icon is only a number, `night` that a trip stays there overnight, `movable` that this may be changed, and `isAlternative` that the route does not lead there. They are removed when the route is updated. */
		setStops(newStops) {
			if (stops.length > 0 || newStops.length > 0) {
				stops = newStops;
				render();
			}
		},
		/** Shows the days of a trip by their distances `from` and `to`, with their `name` and `color`, and whether they are `faded`. They are removed when the route is updated. */
		setDays(newDays) {
			if (days.length > 0 || newDays.length > 0) {
				days = newDays;
				render();
			}
		},
		/** Points out the sections with this surface, or none with null. */
		highlightSurface(surface) {
			highlightedSurface = surface;
			highlightBand();
		},
		/** Points out the trails with this difficulty, or none with null. */
		highlightTrail(trail) {
			highlightedTrail = trail;
			highlightBand();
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
