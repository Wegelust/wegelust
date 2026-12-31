import { loadRecording, loadTour, recordingLines, sharedLines, tourLines } from "./api.js";
import { ROUTE_COLOR, TOUR_COLORS } from "./colors.js";
import { formatKilometers } from "./format.js";

const TOUR = /^\/touren\/(\d+)$/;
/** Tours without a line on the map are loaded when the pointer rests on one, not for all it passes. */
const REST_MILLIS = 80;
/** Usually the lines are there before, then a note would only flicker. */
const NOTE_MILLIS = 300;

/** Where more lines are next to each other, a click moves closer instead of asking for one of them. */
const MAX_CHOICE = 10;
/** From here on lines next to each other share a road. */
const NEAR_ZOOM = 13;
const ZOOM_STEP = 2.5;

/** `path` is that of the tour or the ride whose line this is. */
const toLine = (path, paths) => ({ id, properties, geometry }) => ({
	id, path: path(id, properties), name: properties.name, color: TOUR_COLORS[properties.color], coordinates: geometry.coordinates, paths: paths(id, properties),
	rides: properties.rides, distance: properties.distance,
});
/** Each kind of tours has its lines. Rides along the same way share one, so a line has the paths of all its entries. */
const KINDS = {
	planned: { source: tourLines, toLine: toLine((id) => `/touren/${id}`, (id) => [`/touren/${id}`]) },
	ridden: {
		source: recordingLines, toLine: toLine((id) => `/aufzeichnungen/${id}`, (_, { rides }) => rides.map((id) => `/aufzeichnungen/${id}`)),
	},
	shared: { source: sharedLines, toLine: toLine((_, { paths }) => paths[0], (_, { paths }) => paths) },
};

/**
 * Shows all tours of a list on the map and connects them with the list in the panel. Hovering or focusing one side
 * emphasizes the other one, without moving the map. Tours are identified by the path of their entry.
 *
 * There are two ways to look at a tour. Clicking its line opens a preview: it is emphasized, while the list and the
 * other lines stay. The map moves to the whole line, and stays there when the preview is closed. `onPreview` receives the paths of the entries that belong to it, none after it was closed.
 * Selecting a tour shows nothing but this one. Clicks on the map do not end that, they are passed to `onBackground`.
 */
export function createTourLines(routeMap, panel, { onPreview, onBackground }) {
	const { map } = routeMap;
	const label = routeMap.createLabel();
	const note = document.querySelector("#tours-loading");
	const recordings = new Map();
	let visible = false;
	let data = null;
	/** What the map has been told to show. */
	let drawn = null;
	let lines = [];
	let selected = null;
	/** One of the tours whose line is previewed. */
	let preview = null;
	/** The paths of the entries that are left by a filter, null for all. Lines without any of them are not shown. */
	let filter = null;
	let highlighted = null;
	/** The popup that asks which one of several lines is meant. */
	let choice = null;
	/** Whether the pointer on the map caused the highlight. */
	let fromMap = false;
	let loading = 0;
	let rest = null;
	/** Whether loading the lines takes long enough to tell. */
	let slow = false;
	let noteTimer = null;

	/** Several rides along the same way have a common entry, with the path of one of them. */
	const ITEM = "[data-path], [data-way]";
	const pathOf = (item) => item?.dataset.path ?? item?.dataset.way ?? null;
	const items = () => [...panel.querySelectorAll(ITEM)];
	const lineOf = (path) => lines.find(({ paths }) => paths.includes(path));
	/** The line that is drawn as the route, in front of the others. */
	const activeLine = () => lineOf(selected ?? preview);

	/** Loads a tour or recording with all its points. */
	function load(path) {
		const tour = path.match(TOUR);
		if (tour) {
			return loadTour(tour[1]);
		}
		if (!recordings.has(path)) {
			const recording = loadRecording(path.split("/").at(-1));
			recordings.set(path, recording);
			recording.catch(() => recordings.delete(path));
		}
		return recordings.get(path);
	}

	/** A selected tour is shown without the others, so nobody waits for them. */
	function showNote() {
		note.hidden = !slow || Boolean(selected);
	}

	function setLoading(isLoading) {
		clearTimeout(noteTimer);
		slow = false;
		showNote();
		if (isLoading) {
			noteTimer = setTimeout(() => {
				slow = true;
				showNote();
			}, NOTE_MILLIS);
		}
	}

	/** What has been loaded may have been changed by an import. */
	function forgetRecordings() {
		recordings.clear();
	}

	function drawHighlight(path) {
		clearTimeout(rest);
		routeMap.setHighlight(null);
		if (!path || path === selected) {
			return;
		}
		const line = lineOf(path);
		if (line) {
			// the active one is already emphasized
			if (line !== activeLine()) {
				routeMap.setHighlight(line.coordinates, line.color);
			}
			return;
		}
		rest = setTimeout(async () => {
			// without the line the entry is still emphasized
			const tour = await load(path).catch(() => null);
			if (tour && path === highlighted && path !== selected) {
				routeMap.setHighlight(tour.coordinates, ROUTE_COLOR);
			}
		}, REST_MILLIS);
	}

	function highlight(path, onMap = false) {
		const changed = path !== highlighted || (onMap && path !== null) !== fromMap;
		fromMap = onMap && path !== null;
		if (!fromMap) {
			label.remove();
			map.getCanvas().style.cursor = "";
		}
		if (!changed) {
			return;
		}
		highlighted = path;
		const paths = fromMap ? lineOf(path).paths : [path];
		items().forEach((item) => item.classList.toggle("is-highlighted", paths.includes(pathOf(item))));
		drawHighlight(path);
	}

	/** The active line keeps its color, also in the list and in the elevation profile. */
	function showColors() {
		items().forEach((item) => {
			const line = lineOf(pathOf(item));
			item.classList.toggle("is-colored", Boolean(line));
			item.style.setProperty("--tour-color", line?.color ?? "");
		});
		const color = activeLine()?.color ?? ROUTE_COLOR;
		routeMap.setRouteColor(color);
		document.body.style.setProperty("--color-route", color);
	}

	/** The list of planned tours appears before it is known how often they have been ridden. */
	function showRides() {
		items().forEach((item) => {
			const element = item.querySelector("[data-rides]");
			const rides = element && lineOf(item.dataset.path)?.rides;
			if (rides > 0) {
				element.textContent = `${rides}× gefahren`;
				element.hidden = false;
			}
		});
	}

	function showActive() {
		const line = activeLine();
		routeMap.setSelectedTour(line?.id ?? null, Boolean(selected ?? preview));
		if (!selected) {
			routeMap.setRoute(line?.coordinates ?? []);
		}
		// the selected tour is the only one
		const shown = selected ? null : data;
		if (shown !== drawn) {
			// there are so many points that the map takes a while
			drawn = shown;
			routeMap.setTours(shown);
		}
		items().forEach((item) =>
			item.classList.toggle("is-previewed", Boolean(preview && line?.paths.length === 1 && line.paths[0] === item.dataset.path)));
		showColors();
		drawHighlight(highlighted);
	}

	const visiblePaths = ({ paths }) => (filter ? paths.filter((path) => filter.has(path)) : paths);

	function applyFilter() {
		routeMap.setVisibleTours(filter && lines.filter((line) => visiblePaths(line).length > 0).map(({ id }) => id));
	}

	function setPreview(path) {
		preview = path;
		showActive();
		showExactly(activeLine());
	}

	/** Replaces the previewed line as soon as all its points are there, those of the overview are only close to the way. */
	async function showExactly(line) {
		// a common line is that of one of the rides, which is not always the first in the list
		const tour = line && !selected && await load(line.path).catch(() => null);
		if (tour && preview && !selected && line === activeLine()) {
			routeMap.setRoute(tour.coordinates);
		}
	}

	function closePreview() {
		if (preview) {
			setPreview(null);
			onPreview([]);
		}
	}

	/** Without the active one, which is already emphasized. Null if there is nothing at all. */
	function linesAt(point) {
		const ids = routeMap.linesAt(point);
		return ids.length > 0 ? ids.map((id) => lines.find((line) => line.id === id)).filter((line) => line && line !== activeLine()) : null;
	}

	map.on("mousemove", ({ point, lngLat }) => {
		if (!visible || map.isMoving()) {
			return;
		}
		const found = linesAt(point) ?? [];
		if (found.length === 0 || selected) {
			highlight(null);
			return;
		}
		const [line] = found;
		const paths = visiblePaths(line);
		highlight(paths[0], true);
		map.getCanvas().style.cursor = "pointer";
		const name = paths.length > 1 ? `${line.name} (${paths.length} Fahrten)` : line.name;
		label.setLngLat(lngLat).setText(found.length > 1 ? `${name} und ${found.length - 1} weitere` : name).addTo(map);
	});
	for (const event of ["mouseout", "movestart"]) {
		map.on(event, () => fromMap && highlight(null));
	}
	function choose(line) {
		closeChoice();
		// first the list, because it may have been reduced to other tours
		highlight(null);
		const paths = visiblePaths(line);
		onPreview(paths);
		setPreview(paths[0]);
		routeMap.fit(line.coordinates, { animate: true });
	}

	/** Returns whether there was one. */
	function closeChoice() {
		if (!choice) {
			return false;
		}
		choice.remove();
		choice = null;
		highlight(null);
		return true;
	}

	/** Only the line on top could be clicked where several ones share a road. */
	function openChoice(found, lngLat) {
		highlight(null);
		const content = document.createElement("div");
		content.className = "line-choice";
		const title = document.createElement("strong");
		title.textContent = `${found.length} Strecken führen hier entlang`;
		const list = document.createElement("ul");
		list.className = "line-choice__list";
		list.append(...found.map((line) => {
			const paths = visiblePaths(line);
			const item = document.createElement("li");
			const button = document.createElement("button");
			button.type = "button";
			button.className = "line-choice__line";
			button.style.setProperty("--tour-color", line.color);
			const name = document.createElement("span");
			name.className = "line-choice__name";
			name.textContent = line.name;
			const detail = document.createElement("span");
			detail.className = "line-choice__detail";
			detail.textContent = [formatKilometers(line.distance), paths.length > 1 && `${paths.length} Fahrten`].filter(Boolean).join(" · ");
			button.append(name, detail);
			button.addEventListener("click", () => choose(line));
			for (const event of ["mouseenter", "focus"]) {
				button.addEventListener(event, () => highlight(paths[0]));
			}
			for (const event of ["mouseleave", "blur"]) {
				button.addEventListener(event, () => highlight(null));
			}
			item.append(button);
			return item;
		}));
		content.append(title, list);
		choice = routeMap.openPopup(content, lngLat);
		choice.on("close", () => {
			choice = null;
			highlight(null);
		});
	}

	map.on("click", ({ point, lngLat }) => {
		if (!visible) {
			return;
		}
		if (selected) {
			onBackground();
			return;
		}
		const hadChoice = closeChoice();
		const found = linesAt(point);
		if (!found) {
			if (!hadChoice) {
				closePreview();
			}
		} else if (found.length === 1) {
			choose(found[0]);
		} else if (found.length > MAX_CHOICE && map.getZoom() < NEAR_ZOOM) {
			// most of them are only close to each other on this scale
			map.easeTo({ zoom: Math.min(map.getZoom() + ZOOM_STEP, NEAR_ZOOM), around: lngLat });
		} else if (found.length > 1) {
			openChoice(found, lngLat);
		}
	});

	for (const event of ["mouseover", "focusin"]) {
		panel.addEventListener(event, ({ target }) => highlight(pathOf(target.closest(ITEM))));
	}
	panel.addEventListener("mouseleave", () => highlight(null));
	panel.addEventListener("focusout", ({ relatedTarget }) => {
		if (!panel.contains(relatedTarget)) {
			highlight(null);
		}
	});

	return {
		load,
		forgetRecordings,
		/** Shows the current "planned", "ridden" or "shared" tours. Has to be called again after they have changed. */
		async show(kind) {
			visible = true;
			highlight(null);
			const current = ++loading;
			const { source, toLine } = KINDS[kind];
			const use = (loaded) => {
				if (loaded !== data) {
					data = loaded;
					lines = data.features.map(toLine);
					applyFilter();
				}
				showActive();
				showRides();
				showExactly(activeLine());
			};
			const known = source.known();
			if (known) {
				use(known);
			} else {
				setLoading(true);
			}
			try {
				const loaded = await source.load();
				if (current === loading && loaded !== known) {
					use(loaded);
				}
			} finally {
				// otherwise others are already being loaded
				if (current === loading) {
					setLoading(false);
				}
			}
		},
		hide() {
			visible = false;
			closeChoice();
			loading++;
			setLoading(false);
			highlight(null);
			data = null;
			lines = [];
			filter = null;
			selected = null;
			setPreview(null);
		},
		setSelected(path) {
			selected = path;
			closeChoice();
			showNote();
			setPreview(null);
		},
		closePreview,
		closeChoice,
		/** Shows only the lines of the entries with these paths, or all with null. */
		setFilter(paths) {
			filter = paths && new Set(paths);
			closeChoice();
			applyFilter();
		},
		/** Emphasizes the line of a ride again, while the list only contains those along the same way. */
		showGroup: (path) => setPreview(path),
	};
}
