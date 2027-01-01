import { element } from "./dom.js";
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
/** The same for the length of the selection. */
const MIN_LENGTH_WIDTH = 60;
/** Pins of places closer to each other than this would cover each other, in pixels. */
const PIN_WIDTH = 20;
/** Places that are not part of the plan leave more space, so that the line stays visible. */
const OPTIONAL_WIDTH = 44;
/** The color of a slope blends into the next one over this length on each side of their border, in pixels. */
const SLOPE_BLEND = 4;
/** Less than this is a click, in pixels. */
const DRAG_THRESHOLD = 4;
/** The id of the gradient with the colors of the slopes. */
const SLOPES_ID = "profile-slopes";
/** A selection is at least this long, in meters. */
const MIN_SELECTION = 1000;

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
 * Elevation along the route. It is drawn in the `.profile__content` of the container, if there is one. Pointer or arrow keys move a crosshair,
 * `onHover` receives the index of the coordinate, or null.
 * `onDragNight` receives the id of a night and the distance it is dragged to, and returns where it would end up: its
 * `distanceFromStart` with a `text`, or null. `onMoveNight` receives the id when it is dropped there, or the direction of an
 * arrow key.
 * `onHoverPoi` receives the id of the place whose pin is below the pointer, or null, and `onSelectPoi` that of a clicked one.
 * A part can be selected by dragging as long as `canSelect` returns true, and then be dragged itself. `onSelect` receives its distances `from` and `to`,
 * or null, and whether that is final or it is still being dragged. `onPlaceSelection` receives where its center is, in pixels from
 * the left.
 */
export function createElevationProfile(container, {
	onHover, onHoverPoi, onSelectPoi, onDragNight, onMoveNight, canSelect = () => false, onSelect = () => {}, onPlaceSelection = () => {},
}) {
	const content = container.querySelector(".profile__content") ?? container;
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
	/** Parts of the route with the `level` of their slope, empty if the line has only one color. */
	let slopes = [];
	let highlightedSurface = null;
	/** How difficult the trails are, empty if there are none or if that does not matter. */
	let trails = [];
	let highlightedTrail = null;
	/** The ids of the emphasized pois. */
	let highlightedPois = [];
	/** The selected part with its distances `from` and `to`, or null. */
	let selection = null;
	let showSelection = () => {};
	/** Ends dragging the selection. */
	let stopSelecting = null;
	/** Whether something has changed while the selection was dragged. */
	let isOutdated = false;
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
		readout.style.left = `${Math.min(Math.max(position - readout.offsetWidth / 2, 0), content.clientWidth - readout.offsetWidth)}px`;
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

	/** The colors of the slopes from the left to the right, as on the map. */
	function createSlopeColors(x) {
		const [left, right] = [x(0), x(distances.at(-1))];
		const gradient = svg("linearGradient", { id: SLOPES_ID, gradientUnits: "userSpaceOnUse", x1: left, x2: right, y1: 0, y2: 0 });
		for (const { level, fromMeters, toMeters } of slopes) {
			const [from, to] = [x(fromMeters), x(toMeters)];
			const blend = Math.min(SLOPE_BLEND, (to - from) / 2);
			gradient.append(...[from + blend, to - blend].map((at) =>
				svg("stop", { class: `profile__slope profile__slope--${level}`, offset: (at - left) / (right - left) })));
		}
		return gradient;
	}

	/** What is more important gets its icon first: nights, the ends of the route, places on it, those next to it and at last mere numbers. */
	function importance({ night, isEnd, isNumber, remembered, optional }) {
		return [night, isEnd, !isNumber && !optional && !remembered, remembered, optional, true].findIndex(Boolean);
	}

	/** A pin on the line for each place. Where there is no space for its icon it is only a dot, or nothing if it is `optional`. */
	function createPins(x, y, top, toMeters) {
		const taken = [];
		const shown = [];
		/** Alternatives are often next to the place they replace, then they are above or below it. */
		const moved = [];
		return [...stops, ...pois].filter(({ distanceFromStart }) => distanceFromStart <= distances.at(-1))
			.sort((a, b) => importance(a) - importance(b))
			.filter(({ optional, distanceFromStart }) => {
				const left = x(distanceFromStart);
				const fits = !optional || !shown.some((other) => Math.abs(other - left) < OPTIONAL_WIDTH);
				if (fits) {
					shown.push(left);
				}
				return fits;
			})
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

	/** Between two distances in any order, and not too short. */
	function between(a, b) {
		const total = distances.at(-1);
		const [from, to] = [Math.min(a, b), Math.max(a, b)];
		if (to - from >= MIN_SELECTION) {
			return { from, to };
		}
		const start = Math.min(Math.max((from + to - MIN_SELECTION) / 2, 0), total - MIN_SELECTION);
		return { from: start, to: start + MIN_SELECTION };
	}

	const canSelectPart = () => distances.at(-1) >= MIN_SELECTION && canSelect();

	function changeSelection(newSelection, isFinal = true) {
		selection = newSelection;
		showSelection();
		onSelect(selection, isFinal);
	}

	/** There is nowhere to move the whole route to, a new part is selected within it instead. */
	const canMoveSelection = () => selection !== null && (selection.from > 0 || selection.to < distances.at(-1));

	/** With the same length, but not beyond the ends of the route. */
	function moved({ from, to }, meters) {
		const shift = Math.min(Math.max(meters, -from), distances.at(-1) - to);
		return { from: from + shift, to: to + shift };
	}

	/**
	 * Selects from the distance to the pointer, until that is released. With `isMove` the selection follows the pointer instead.
	 * Escape brings back the previous selection.
	 */
	function dragSelection(event, element, anchor, toMeters, isMove = false) {
		if (event.button !== 0 || !event.isPrimary || !canSelectPart()) {
			return;
		}
		const listeners = new AbortController();
		const { signal } = listeners;
		const previous = selection;
		let dragging = false;
		const finish = (newSelection) => {
			listeners.abort();
			stopSelecting = null;
			if (dragging) {
				changeSelection(newSelection);
			}
			if (isOutdated) {
				isOutdated = false;
				render();
			}
		};
		stopSelecting = () => {
			listeners.abort();
			stopSelecting = null;
			isOutdated = false;
		};
		signal.addEventListener("abort", () => element.classList.remove("profile__chart--moving"));
		element.setPointerCapture(event.pointerId);
		element.addEventListener("pointermove", (move) => {
			if (dragging || Math.abs(move.clientX - event.clientX) >= DRAG_THRESHOLD) {
				dragging = true;
				element.classList.toggle("profile__chart--moving", isMove);
				const meters = toMeters(move.clientX);
				changeSelection(isMove ? moved(previous, meters - anchor)
					: { from: Math.min(anchor, meters), to: Math.max(anchor, meters) }, false);
			}
		}, { signal });
		element.addEventListener("pointerup", () => {
			const isOutside = selection && (anchor < selection.from || anchor > selection.to);
			if (!dragging && isOutside && element.matches(".profile__chart")) {
				changeSelection(null);
			}
			finish(selection && between(selection.from, selection.to));
		}, { signal });
		element.addEventListener("pointercancel", () => finish(previous), { signal });
		// before the planner does something else
		window.addEventListener("keydown", (key) => {
			if (key.key === "Escape" && dragging) {
				key.preventDefault();
				finish(previous);
			}
		}, { signal, capture: true });
	}

	/** The band behind the selected part, and the handles at its ends. */
	function createSelection(x, top, bottom, toMeters) {
		const area = svg("rect", { class: "profile__selection", y: top, height: bottom - top });
		const lines = [0, 1].map(() => svg("line", { class: "profile__selection-end", y1: top, y2: bottom }));
		const length = svg("text", { class: "profile__selection-length", y: top + 16, "text-anchor": "middle" });
		const band = svg("g");
		band.append(area, ...lines, length);
		const edges = ["from", "to"];
		const handles = edges.map((edge, index) => {
			const handle = element("button", "profile__handle");
			handle.type = "button";
			handle.dataset.edge = edge;
			handle.style.top = `${(top + bottom) / 2}px`;
			handle.setAttribute("role", "slider");
			handle.setAttribute("aria-label", index === 0 ? "Anfang des Abschnitts" : "Ende des Abschnitts");
			handle.setAttribute("aria-valuemin", 0);
			handle.setAttribute("aria-valuemax", Math.round(distances.at(-1)));
			handle.addEventListener("pointerdown", (event) => dragSelection(event, handle, selection[edges[1 - index]], toMeters));
			handle.addEventListener("keydown", (event) => {
				const direction = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1 }[event.key];
				if (!direction || !canSelectPart()) {
					return;
				}
				event.preventDefault();
				const total = distances.at(-1);
				const meters = selection[edge] + (direction * total) / 100;
				changeSelection({
					...selection,
					[edge]: index === 0 ? Math.min(Math.max(meters, 0), selection.to - MIN_SELECTION)
						: Math.max(Math.min(meters, total), selection.from + MIN_SELECTION),
				});
			});
			return handle;
		});
		showSelection = () => {
			band.toggleAttribute("hidden", !selection);
			handles.forEach((handle) => {
				handle.hidden = !selection;
			});
			if (!selection) {
				return;
			}
			area.classList.toggle("profile__selection--movable", canMoveSelection());
			const ends = [x(selection.from), x(selection.to)];
			area.setAttribute("x", ends[0]);
			area.setAttribute("width", ends[1] - ends[0]);
			length.setAttribute("x", (ends[0] + ends[1]) / 2);
			length.textContent = ends[1] - ends[0] < MIN_LENGTH_WIDTH ? "" : formatKilometers(selection.to - selection.from);
			ends.forEach((end, index) => {
				lines[index].setAttribute("x1", end);
				lines[index].setAttribute("x2", end);
				handles[index].style.left = `${end}px`;
				handles[index].setAttribute("aria-valuenow", Math.round(selection[edges[index]]));
				handles[index].setAttribute("aria-valuetext", formatKilometers(selection[edges[index]]));
			});
			onPlaceSelection((ends[0] + ends[1]) / 2);
		};
		showSelection();
		return { band, handles };
	}

	function render() {
		// the last route stays in the box while it fades out
		if (container.hidden || content.clientHeight === 0) {
			return;
		}
		// the pointer holds one of the elements
		if (stopSelecting) {
			isOutdated = true;
			return;
		}
		const focusedEdge = document.activeElement?.closest(".profile__handle")?.dataset.edge;
		const hadFocus = content.contains(document.activeElement);
		content.replaceChildren();
		const width = content.clientWidth;
		const height = content.clientHeight;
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
			"aria-label": `Höhenprofil: ${formatKilometers(total)}, tiefster Punkt ${formatMeters(min)}, höchster Punkt ${formatMeters(max)}. Pfeiltasten zeigen einzelne Stellen${canSelectPart() ? ", mit Umschalt wählen sie einen Abschnitt" : ""}.`,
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
			const line = svg("path", { class: "profile__line", d: path });
			if (slopes.length > 0 && days.length === 0) {
				line.style.stroke = `url(#${SLOPES_ID})`;
			}
			group.append(
				svg("path", { class: "profile__area", d: `${path}L${x(distances[end])},${bottom}L${x(distances[start])},${bottom}Z` }),
				line,
			);
			return group;
		}
		if (days.length === 0) {
			if (slopes.length > 0) {
				chart.append(createSlopeColors(x));
			}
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
		const { band: selected, handles } = createSelection(x, top, bottom, toMeters);
		chart.append(selected);
		const crosshair = svg("line", { class: "profile__crosshair", y1: top, y2: bottom, hidden: "" });
		chart.append(crosshair);
		const readout = document.createElement("div");
		readout.className = "profile__readout";
		readout.hidden = true;
		readout.setAttribute("aria-live", "polite");
		content.append(chart, ...createPins(x, y, top, toMeters), ...handles, readout);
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
		chart.addEventListener("pointerenter", () => chart.classList.toggle("profile__chart--selectable", canSelectPart()));
		chart.addEventListener("pointerdown", (event) => {
			const meters = toMeters(event.clientX);
			const isInside = selection !== null && meters >= selection.from && meters <= selection.to;
			dragSelection(event, chart, meters, toMeters, isInside && canMoveSelection());
		});
		chart.addEventListener("pointerleave", () => show(null));
		chart.addEventListener("blur", () => show(null));
		chart.addEventListener("keydown", (event) => {
			const direction = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
			if (direction) {
				event.preventDefault();
				const current = active === null ? 0 : distances[active] + (direction * total) / 100;
				const next = indexAt(distances, Math.min(Math.max(current, 0), total));
				show(event.shiftKey && canSelectPart() ? extendSelection(active ?? 0, next, direction) : next);
			}
		});
		if (hadFocus) {
			(selection && handles.find(({ dataset }) => dataset.edge === focusedEdge) || chart).focus();
		}
	}

	/** Moves the end of the selection that is at the crosshair, or begins a new one there. Returns the index of the moved end. */
	function extendSelection(current, next, direction) {
		const { from, to } = selection ?? {};
		const meters = distances[current];
		const other = meters === to ? from : meters === from ? to : meters;
		let end = next;
		while (Math.abs(distances[end] - other) < MIN_SELECTION) {
			end += direction;
			if (end < 0 || end >= distances.length) {
				return current;
			}
		}
		changeSelection({ from: Math.min(other, distances[end]), to: Math.max(other, distances[end]) });
		return end;
	}

	container.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && selection && !event.defaultPrevented) {
			event.preventDefault();
			changeSelection(null);
		}
	});

	new ResizeObserver(render).observe(content);

	function useDays(newDays) {
		days = newDays;
		container.classList.toggle("profile--days", days.length > 0);
	}

	function useSurfaces(newSurfaces, newTrails) {
		surfaces = newSurfaces;
		trails = newTrails;
		container.classList.toggle("profile--trails", trails.length > 0);
		container.classList.toggle("profile--surfaces", surfaces.length > 0);
	}

	return {
		/**
		 * Hidden if there is no route, or if an imported file contains no elevation. The surfaces are sections with
		 * `fromMeters` and `toMeters`, or empty if they are not known. So are the trails. The line has the colors of the `newSlopes`.
		 */
		update(newCoordinates, newDistances, newSurfaces, newTrails, newSlopes = []) {
			stopSelecting?.();
			selection = null;
			coordinates = newCoordinates;
			distances = newDistances;
			slopes = newSlopes;
			useSurfaces(newSurfaces, newTrails);
			active = null;
			climbs = [];
			pauses = [];
			stops = [];
			useDays([]);
			emphasized = [];
			onHover(null);
			container.hidden =
				coordinates.length < 2 || distances.at(-1) === 0 || coordinates.some((coordinate) => coordinate.length < 3);
			container.inert = container.hidden;
			render();
		},
		/** Ends the selection of a part. */
		clearSelection() {
			if (selection) {
				changeSelection(null);
			}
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
		 * `remembered`, or `optional` and only shown where there is enough space. They stay when the route is updated.
		 */
		setPois(newPois) {
			if (pois.length > 0 || newPois.length > 0) {
				pois = newPois;
				render();
			}
		},
		/** Shows places the route leads to, like those next to it. `isNumber` tells that the icon is only a number, `isEnd` that the route begins or ends there, `night` that a trip stays there overnight, `movable` that this may be changed, and `isAlternative` that the route does not lead there. They are removed when the route is updated. */
		setStops(newStops) {
			if (stops.length > 0 || newStops.length > 0) {
				stops = newStops;
				render();
			}
		},
		/** Shows the days of a trip by their distances `from` and `to`, with their `name` and `color`, and whether they are `faded`. They are removed when the route is updated. */
		setDays(newDays) {
			if (days.length > 0 || newDays.length > 0) {
				useDays(newDays);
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
