import { loadRecording, loadTour, loadTourLines } from "./api.js";
import { ROUTE_COLOR, TOUR_COLORS } from "./route-map.js";

const TOUR = /^\/touren\/(\d+)$/;
/** Recordings are loaded when the pointer rests on one, not for all it passes. */
const REST_MILLIS = 80;

/**
 * Shows all tours on the map and connects them with the list in the panel. Hovering or focusing one side
 * emphasizes the other one, without moving the map. Recordings only appear on the map while they are
 * emphasized in the list. Lines are identified by the path of their entry.
 *
 * `onSelect` receives the path of the line that was clicked on the map, or null to clear the selection.
 */
export function createTourLines(routeMap, panel, onSelect) {
	const { map } = routeMap;
	const label = routeMap.createLabel();
	const recordings = new Map();
	let visible = false;
	let tours = [];
	let selected = null;
	let highlighted = null;
	/** Whether the pointer on the map caused the highlight. */
	let fromMap = false;
	let loading = 0;
	let rest = null;

	const items = () => [...panel.querySelectorAll("[data-path]")];
	const tour = (path) => tours.find(({ id }) => id === tourId(path));
	const tourColor = (path) => TOUR_COLORS[tour(path)?.properties.color] ?? ROUTE_COLOR;
	const tourId = (path) => Number(path?.match(TOUR)?.[1]) || null;

	/** Loads a tour or recording with all its points. */
	function load(path) {
		if (tourId(path)) {
			return loadTour(tourId(path));
		}
		if (!recordings.has(path)) {
			const recording = loadRecording(path.split("/").at(-1));
			recordings.set(path, recording);
			recording.catch(() => recordings.delete(path));
		}
		return recordings.get(path);
	}

	function drawHighlight(path) {
		clearTimeout(rest);
		routeMap.setHighlight(null);
		// the selected one is already emphasized
		if (!path || path === selected) {
			return;
		}
		if (tourId(path)) {
			routeMap.setHighlight(tour(path)?.geometry.coordinates, tourColor(path));
			return;
		}
		rest = setTimeout(async () => {
			// without the line the entry is still emphasized
			const recording = await load(path).catch(() => null);
			if (recording && path === highlighted && path !== selected) {
				routeMap.setHighlight(recording.coordinates, ROUTE_COLOR);
			}
		}, REST_MILLIS);
	}

	function highlight(path, onMap = false) {
		fromMap = onMap && path !== null;
		if (!fromMap) {
			label.remove();
			map.getCanvas().style.cursor = "";
		}
		if (path === highlighted) {
			return;
		}
		highlighted = path;
		items().forEach((item) => item.classList.toggle("is-highlighted", item.dataset.path === path));
		drawHighlight(path);
	}

	/** The selected tour keeps its color, also in the list and in the elevation profile. */
	function showColors() {
		items().forEach((item) => {
			const known = Boolean(tour(item.dataset.path));
			item.classList.toggle("is-colored", known);
			item.style.setProperty("--tour-color", known ? tourColor(item.dataset.path) : "");
		});
		const color = visible ? tourColor(selected) : ROUTE_COLOR;
		routeMap.setRouteColor(color);
		document.body.style.setProperty("--color-route", color);
	}

	function pathAt(point) {
		const line = routeMap.lineAt(point);
		return line === "route" ? selected : line && `/touren/${line}`;
	}

	map.on("mousemove", ({ point, lngLat }) => {
		if (!visible || map.isMoving()) {
			return;
		}
		const path = pathAt(point);
		const item = items().find(({ dataset }) => dataset.path === path);
		if (!item) {
			highlight(null);
			return;
		}
		highlight(path, true);
		map.getCanvas().style.cursor = "pointer";
		label.setLngLat(lngLat).setText(item.querySelector(".tour-list__name").textContent).addTo(map);
	});
	for (const event of ["mouseout", "movestart"]) {
		map.on(event, () => fromMap && highlight(null));
	}
	map.on("click", ({ point }) => {
		if (!visible) {
			return;
		}
		const path = pathAt(point);
		if (path || selected) {
			onSelect(path);
		}
	});

	for (const event of ["mouseover", "focusin"]) {
		panel.addEventListener(event, ({ target }) => highlight(target.closest("[data-path]")?.dataset.path ?? null));
	}
	panel.addEventListener("mouseleave", () => highlight(null));
	panel.addEventListener("focusout", ({ relatedTarget }) => {
		if (!panel.contains(relatedTarget)) {
			highlight(null);
		}
	});

	return {
		load,
		/** Shows the current tours. Has to be called again after they have changed. */
		async show() {
			visible = true;
			highlight(null);
			const current = ++loading;
			const data = await loadTourLines();
			if (current === loading) {
				tours = data.features;
				routeMap.setTours(data);
				showColors();
			}
		},
		hide() {
			visible = false;
			loading++;
			highlight(null);
			routeMap.setTours(null);
			showColors();
		},
		setSelected(path) {
			selected = path;
			routeMap.setSelectedTour(tourId(path), path !== null);
			showColors();
			drawHighlight(highlighted);
		},
	};
}
