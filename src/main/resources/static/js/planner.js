import { calculateRoute, createTour, loadTour, updateTour } from "./api.js";
import { setupBaseMap, setupLayerList } from "./base-map.js";
import { createDetours, detoursOf } from "./detours.js";
import { createElevationProfile } from "./elevation-profile.js";
import { formatAscent, formatDuration, formatKilometers, formatMeters } from "./format.js";
import { setupHeatmap } from "./heatmap.js";
import { createHistory } from "./history.js";
import { REMOVE_ICON } from "./icons.js";
import { describeClimb } from "./import-preview.js";
import { cumulativeDistances, distance, indexAt, project } from "./line.js";
import { createPoiSearch, iconOf, nameOf, titleOf } from "./pois.js";
import { createRouteHandle } from "./route-handle.js";
import { createRouteHover } from "./route-hover.js";
import { createMap } from "./route-map.js";
import { createRoutePreview } from "./route-preview.js";
import { blendSlopes } from "./slopes.js";
import { makeSortable } from "./sortable.js";
import { setupSpeed } from "./speed.js";
import { insertionIndex, returnsToStart, stopsAround } from "./stops.js";
import { createSuggestions } from "./suggestions.js";
import { setupTooltips } from "./tooltip.js";
import { createTourDetail } from "./tour-detail.js";
import { setupViews } from "./views.js";

const $ = (selector) => document.querySelector(selector);
const settings = $("#settings");
const saveForm = $("#save");
const saveError = $("#save-error");
const panel = $("#panel");
const errorMessage = $("#error");
const summary = $("#summary");
const waypointList = $("#waypoints");
const hint = $("#hint");
const historyButtons = $("#history");
const undoButton = $("#undo");
const redoButton = $("#redo");
const resetButton = $("#reset");

/** The saved tour that is edited, null for a new route. */
let tourId = null;
/** Counts opened tours, to ignore what belongs to a previous one. */
let openings = 0;
let waypoints = [];
/** Remembered places, which the route does not lead to. */
let pois = [];
/** The places that waypoints refer to by their id. Those of removed waypoints stay, because that can be undone. */
let waypointPois = new Map();
let route = null;
/** Whether the route is a file that has not been imported yet. */
let previewingImport = false;
let markers = [];
/** The named waypoints in the elevation profile by their index. */
let stopPlaces = {};
/** The places the saved tour that is looked at leads to, with their markers, by the index of their waypoint. */
let tourStops = new Map();
/** The waypoint that stays emphasized on the map. */
let marked = null;
let calculation = null;
/** Looks for the detours of the saved tour that is looked at. */
let tourDetours = null;
/** What the preview shows while a waypoint is held, otherwise null. */
let held = null;
/** What has been saved of the edited tour, to recognize changes. */
let savedState = null;
let saving = null;
/** The mode of the current waypoints, which are kept while looking for suggestions. */
let routeMode = "A_TO_B";

setupTooltips();

const routeMap = createMap("map", coveredByControls, document.body.dataset);
const position = element("div", "marker marker--position");
let positionMarker = null;

/** Shows a place of the route on the map, or none. */
function showPosition(lngLat) {
	positionMarker?.remove();
	positionMarker = lngLat && routeMap.addMarker(position, lngLat);
}

const profile = createElevationProfile($("#profile"), {
	onHover: (index) => showPosition(index === null ? null : route.coordinates[index].slice(0, 2)),
	onHoverPoi(id) {
		const stop = stopIndex(id);
		highlightMarkers(stop);
		tourStops.forEach(({ marker }, index) => marker.getElement().classList.toggle("marker--highlighted", index === stop));
		poiSearch.hover(stop === -1 ? id : null);
	},
	onSelectPoi(id) {
		const stop = stopIndex(id);
		if (stop === -1) {
			poiSearch.toggle(id);
		} else if (views.plannerVisible()) {
			mark(stop);
		} else {
			routeMap.focus(route.coordinates[indexAt(route.distances, stopPlaces[stop].distanceFromStart)].slice(0, 2),
				Math.max(routeMap.map.getZoom(), 14));
			if (tourStops.has(stop)) {
				poiSearch.toggleInfo(tourStops.get(stop).poi);
			}
		}
	},
});
const poiSearch = createPoiSearch(routeMap, profile, {
	onAdd: insertPoi, onRemember: rememberPoi, onForget: forgetPoi, onEmphasize: (poi) => detours.highlight(poi?.id ?? null),
});
const detours = createDetours(routeMap, calculateRoute, (descriptions) => poiSearch.setDetours(descriptions));
const preview = createRoutePreview(routeMap, (stops) =>
	calculateRoute({ waypoints: stops, mode: "A_TO_B", profile: bikeProfile() }));
const routeHandle = createRouteHandle(routeMap, editableRoute, {
	onClick: () => poiSearch.deselect(),
	onHover: (distanceFromStart) => profile.show(distanceFromStart),
	onInsert: (position, distanceFromStart) => insertWaypoint(unnamedWaypoint(position), distanceFromStart),
	onDrag(position, distanceFromStart) {
		const index = insertionIndex(stops(), route, distanceFromStart);
		showPreview({
			waypoints: waypoints.toSpliced(index, 0, unnamedWaypoint(position)), index, replacedLegs: [index - 1],
		});
	},
	onCancel: removePreview,
});
// while planning the handle already follows the pointer
createRouteHover(routeMap, () => (views.plannerVisible() ? null : route), (place) => {
	showPosition(place?.lngLat ?? null);
	profile.show(place?.distanceFromStart ?? null);
});
setupBaseMap(routeMap);
const reloadHeatmap = setupHeatmap(routeMap);
setupLayerList();
const detail = createTourDetail(routeMap, profile, $("#tours"));

const mode = () => settings.elements.mode.value;
const editedTour = (name) => ({
	name, mode: routeMode, profile: bikeProfile(), waypoints, pois,
	waypointPois: [...new Set(waypoints.map(({ poiId }) => poiId))].filter((id) => waypointPois.has(id)).map((id) => waypointPois.get(id)),
});
/** What tells between which waypoints a new one belongs. */
const stops = () => ({ waypoints, mode: mode() });
const editorState = () => JSON.stringify(editedTour(enteredName()));
const enteredName = () => saveForm.elements.name.value.trim();
/** Each kind of bike has its own choice of profiles. */
const profileChoice = () => settings.elements[`profile-${settings.elements.bike.value}`];
const bikeProfile = () => profileChoice().value;

const steps = createHistory(showHistory);
/** What can be undone. While looking for suggestions the route keeps its mode. */
const routeState = () => ({
	waypoints: [...waypoints], pois, mode: suggesting() ? routeMode : mode(), profile: bikeProfile(),
});

const speed = setupSpeed(() => settings.elements.bike.value, showDuration);

const suggesting = () => mode() === "SUGGESTIONS";
const suggestions = createSuggestions(routeMap, bikeProfile, (suggestion, supply) => {
	settings.elements.mode.value = "ROUND_TRIP";
	const applied = [...suggestion.waypoints];
	waypoints = applied;
	suggestion.supply?.stops.forEach((poi) => waypointPois.set(poi.id, storedPoi(poi)));
	modeChanged().then(() => {
		// something else may have been opened or changed in the meantime
		if (!route || suggesting() || waypoints !== applied) {
			return;
		}
		routeMap.fit(route.coordinates);
		if (supply) {
			poiSearch.search("Verpflegung", supply);
		}
	});
});

function element(name, className, text = "") {
	const result = document.createElement(name);
	result.className = className;
	result.textContent = text;
	return result;
}

/** Pixels on each side of the map that are hidden behind the floating controls. */
function coveredByControls() {
	const map = $("#map").getBoundingClientRect();
	const panel = $(".planner__panel:not([hidden])").getBoundingClientRect();
	const chart = $("#profile");
	// where it will be, it may still be moving there
	const chartTop = chart.hidden ? map.bottom : chart.offsetTop;
	// on small screens the panel is at the bottom and as wide as the map
	const below = panel.width > map.width / 2;
	return {
		top: $("#navigation").getBoundingClientRect().bottom - map.top,
		right: 0,
		bottom: map.bottom - (below ? Math.min(panel.top, chartTop) : chartTop),
		left: below ? 0 : panel.right - map.left,
	};
}

/** Either the suggestions or the current route are visible. */
function modeChanged() {
	if (!suggesting()) {
		routeMode = mode();
	}
	suggestions.setActive(suggesting(), waypoints[0]);
	$("#stops").hidden = suggesting();
	showHistory();
	return waypointsChanged();
}

function showProfileChoice() {
	settings.querySelectorAll("[data-bike]").forEach((choice) => {
		choice.hidden = choice.dataset.bike !== settings.elements.bike.value;
	});
	speed.show();
}

function selectBikeProfile(profile) {
	settings.elements.bike.value = profile.split("_")[0];
	profileChoice().value = profile;
	showProfileChoice();
}

function showError(message) {
	errorMessage.textContent = message;
	errorMessage.hidden = !message;
}

function showSaveError(message) {
	saveError.textContent = message;
	saveError.hidden = !message;
}

const waypointSymbol = (index) => (index === 0 ? "S" : String(index));

const stopName = (index) => (index === 0 ? "Start" : `Wegpunkt ${index}`);

/** The pin of a waypoint that is a place: what it is, with the number of the waypoint as a badge. */
function createPoiPin(poi, index) {
	const pin = element("div", "marker marker--poi marker--stop", iconOf(poi));
	pin.dataset.badge = waypointSymbol(index);
	pin.tabIndex = 0;
	pin.setAttribute("role", "button");
	pin.setAttribute("aria-label", `${titleOf(poi)}, ${stopName(index)}`);
	pin.addEventListener("click", () => poiSearch.toggleInfo(poi));
	pin.addEventListener("keydown", (event) => {
		if (event.key === "Enter" || event.key === " ") {
			event.preventDefault();
			poiSearch.toggleInfo(poi);
		}
	});
	return pin;
}

/** Shows the places a saved tour leads to on the map. Null removes them. */
function showTourStops(tour) {
	tourStops.forEach(({ marker }) => marker.remove());
	tourStops = new Map();
	const places = poisById(tour?.waypointPois);
	(tour?.waypoints ?? []).forEach(({ poiId, lon, lat }, index) => {
		const poi = places.get(poiId);
		if (poi) {
			const pin = createPoiPin(poi, index);
			pin.title = titleOf(poi);
			// the click must not deselect what it has just selected
			pin.addEventListener("click", (event) => event.stopPropagation());
			tourStops.set(index, { poi, marker: routeMap.addMarker(pin, [lon, lat]) });
		}
	});
}

function waypointName(index) {
	const { label, poiId } = waypoints[index];
	const poi = waypointPois.get(poiId);
	if (poi || label) {
		return poi ? nameOf(poi) : label;
	}
	if (index === 0) {
		return "Start";
	}
	return index === waypoints.length - 1 && !returnsToStart(mode()) ? "Ziel" : `Wegpunkt ${index}`;
}

/** Emphasizes the marked waypoint, and the one with the given index. */
function highlightMarkers(index = -1) {
	markers.forEach((marker, i) => {
		marker.getElement().classList.toggle("marker--highlighted", i === index || waypoints[i] === marked);
	});
}

function mark(index) {
	const waypoint = waypoints[index];
	marked = marked === waypoint ? null : waypoint;
	waypointList.querySelectorAll(".stop__name[aria-pressed]").forEach((name, i) => {
		name.setAttribute("aria-pressed", waypoints[i] === marked);
	});
	highlightMarkers(index);
	if (marked && !routeMap.isVisible([waypoint.lon, waypoint.lat])) {
		routeMap.focus([waypoint.lon, waypoint.lat]);
	}
}

function moveWaypoint(from, to) {
	waypoints.splice(to, 0, ...waypoints.splice(from, 1));
	waypointsChanged();
}

function renderWaypoints() {
	markers.forEach((marker) => marker.remove());
	markers = [];
	if (suggesting()) {
		return;
	}
	markers = waypoints.map((waypoint, index) => {
		const poi = waypointPois.get(waypoint.poiId);
		const pin = poi ? createPoiPin(poi, index) : element("div", "marker", waypointSymbol(index));
		pin.title = waypointName(index);
		pin.addEventListener("click", (event) => event.stopPropagation());
		const marker = routeMap.addMarker(pin, [waypoint.lon, waypoint.lat], { draggable: true });
		// a moved waypoint is no longer the named place
		const movedWaypoint = () => unnamedWaypoint(marker.getLngLat().wrap());
		marker.on("dragstart", () => poiSearch.deselect());
		marker.on("move", () => showPreview({
			waypoints: waypoints.with(index, movedWaypoint()), index,
			// the first one of a round trip is also at the end of the last leg
			replacedLegs: [index === 0 ? waypoints.length - 1 : index - 1, index],
		}));
		marker.on("dragend", () => {
			const moved = movedWaypoint();
			if (marked === waypoint) {
				marked = moved;
			}
			waypoints[index] = moved;
			waypointsChanged();
		});
		return marker;
	});
	highlightMarkers();

	const items = waypoints.map((_, index) => createStop(index));
	if (returnsToStart(mode()) && waypoints.length > 1) {
		const back = element("li", "stop stop--return");
		back.append(element("span", "stop__symbol", "S"), element("span", "stop__name", "Zurück am Start"),
			element("span", "stop__distance"));
		items.push(back);
	}
	waypointList.replaceChildren(...items);
	showDistances();
	$("#clear").hidden = waypoints.length === 0;

	hint.hidden = waypoints.length > 1;
	hint.textContent = waypoints.length === 0
		? "Klicke auf die Karte, um den Startpunkt zu setzen."
		: "Klicke auf die Karte, um den nächsten Wegpunkt zu setzen.";
}

function createStop(index) {
	const name = waypointName(index);
	const item = element("li", "stop stop--sortable");

	const handle = element("button", "stop__handle");
	handle.type = "button";
	handle.title = "Ziehen oder mit den Pfeiltasten verschieben";
	handle.setAttribute("aria-label", `${name} verschieben, Position ${index + 1} von ${waypoints.length}`);
	handle.addEventListener("keydown", (event) => {
		const to = index + ({ ArrowUp: -1, ArrowDown: 1 }[event.key] ?? 0);
		if (to === index) {
			return;
		}
		event.preventDefault();
		if (waypoints[to]) {
			moveWaypoint(index, to);
			waypointList.querySelectorAll(".stop__handle")[to].focus();
		}
	});

	const label = element("button", "stop__name", name);
	label.type = "button";
	label.title = name;
	label.setAttribute("aria-pressed", waypoints[index] === marked);
	label.addEventListener("click", () => mark(index));

	const remove = element("button", "icon-button");
	remove.innerHTML = REMOVE_ICON;
	remove.type = "button";
	remove.dataset.noDrag = "";
	remove.setAttribute("aria-label", `${name} entfernen`);
	remove.addEventListener("click", () => {
		waypoints.splice(index, 1);
		waypointsChanged();
	});

	for (const event of ["mouseenter", "focusin"]) {
		item.addEventListener(event, () => highlightMarkers(index));
	}
	for (const event of ["mouseleave", "focusout"]) {
		item.addEventListener(event, () => highlightMarkers());
	}
	item.append(handle, element("span", "stop__symbol", waypointSymbol(index)), label,
		element("span", "stop__distance"), remove);
	return item;
}

/** The items stay in place, because one of them may be dragged or focused when the route arrives. */
function showDistances() {
	waypointList.querySelectorAll(".stop__distance").forEach((distance, index) => {
		const meters = route?.waypointDistances?.[index];
		distance.textContent = meters === undefined ? "" : formatKilometers(meters);
	});
}

/** Shows the route in the color of its slopes. */
function drawSlopes() {
	const slopes = route?.slopes ?? [];
	$("#slopes").hidden = slopes.length === 0;
	if (slopes.length === 0) {
		routeMap.setRoute(route?.coordinates ?? []);
		return;
	}
	routeMap.setRouteParts(blendSlopes(route, routeMap.metersPerPixel()));
}

/** Shows a line on the map with its elevation. */
function drawRoute(newRoute) {
	route = newRoute && { ...newRoute, distances: cumulativeDistances(newRoute.coordinates) };
	routeMap.setRoute(route?.coordinates ?? []);
	profile.update(route?.coordinates ?? [], route?.distances ?? []);
}

const poisById = (list = []) => new Map(list.map((poi) => [poi.id, poi]));

const STOP_ID = "waypoint/";
/** The index of the waypoint with this id in the elevation profile, or -1 if it is another place. */
const stopIndex = (id) => (id?.startsWith(STOP_ID) ? Number(id.slice(STOP_ID.length)) : -1);

/** Shows the waypoints that are places in the elevation profile. Of those with nothing but a name the type is not known. */
function showStops(stops, places, distanceOf) {
	stopPlaces = {};
	stops.forEach((stop, index) => {
		const poi = places.get(stop.poiId);
		if (poi || stop.label) {
			stopPlaces[index] = {
				id: `${STOP_ID}${index}`, icon: poi ? iconOf(poi) : waypointSymbol(index), isNumber: !poi,
				label: `${poi ? titleOf(poi) : stop.label}, ${stopName(index)}`,
				distanceFromStart: distanceOf(stop, index),
			};
		}
	});
	profile.setStops(Object.values(stopPlaces));
}

/** Marks the climbs of the route in its elevation profile. */
function markClimbs() {
	profile.setPlaces(route.climbs.map(({ fromMeters, toMeters }) => ({ from: fromMeters, to: toMeters })), []);
}

/** Shows a file that has not been imported yet like a planned route, or removes it with null. */
function showImport(file) {
	if (!file && !previewingImport) {
		return;
	}
	previewingImport = Boolean(file);
	drawRoute(file);
	drawSlopes();
	poiSearch.setReadOnly(file?.pois ?? [], route, $("#import-places-list"));
	if (file) {
		markClimbs();
		routeMap.fit(route.coordinates, { animate: true });
	}
}

/** Shows the route that is being planned. */
function showRoute(newRoute) {
	drawRoute(newRoute);
	drawSlopes();
	poiSearch.setRoute(route);
	summary.hidden = !route;
	if (!route) {
		return;
	}
	markClimbs();
	// a saved route does not tell where its waypoints are until it is calculated again
	if (route.waypointDistances) {
		showStops(waypoints, waypointPois, (_, index) => route.waypointDistances[index]);
	}
	$("#distance").textContent = formatKilometers(route.distanceMeters);
	$("#ascent").textContent = formatAscent(route.ascentMeters);
	$("#climb-row").hidden = !route.steepest;
	$("#climb").textContent = describeClimb(route.steepest) ?? "";
	showDuration();
}

function showDuration() {
	if (route && speed.value() > 0) {
		$("#duration").textContent = formatDuration(route.distanceMeters / 1000 / speed.value());
	}
}

/** Only the legs before and after the held waypoint are calculated, the others stay as they are. */
function showPreview(moved) {
	const { waypoints: changed, index, replacedLegs } = moved;
	if (changed.length < 2) {
		return;
	}
	if (!held) {
		fadeLegs(replacedLegs);
	}
	held = moved;
	preview.show(stopsAround({ waypoints: changed, mode: mode() }, index));
}

function fadeLegs(legs) {
	// while loading the route does not belong to the current waypoints yet
	if (!route?.waypointDistances || "loading" in panel.dataset) {
		return;
	}
	const ends = route.waypointDistances.map((distance) => indexAt(route.distances, distance));
	routeMap.setRouteParts(ends.slice(1).map((end, leg) => ({
		coordinates: route.coordinates.slice(ends[leg], end + 1),
		faded: legs.includes(leg),
		slope: 0,
	})));
}

function removePreview() {
	held = null;
	preview.remove();
	drawSlopes();
}

/** Shows how the route would run through each remembered place, if only that was added, and what that costs. */
function showDetours() {
	// what is visible stays until the route arrives
	if ("loading" in panel.dataset) {
		return;
	}
	detours.show(route?.coordinates ?? [], !route?.waypointDistances || suggesting() ? []
		: detoursOf({ ...stops(), profile: bikeProfile(), pois }, route));
}

/** Shows the remembered places of a saved tour like while planning, but they can not be changed. Null removes them. */
async function showTourPois(tour) {
	tourDetours?.abort();
	const current = new AbortController();
	tourDetours = current;
	const places = tour?.pois ?? [];
	detours.show([], []);
	// those of an imported route have never been chosen
	poiSearch.setReadOnly(places, route, $("#tour-pois"), tour?.mode === "IMPORTED" ? undefined : true);
	if (places.length === 0) {
		return;
	}
	const shown = route;
	try {
		// an imported route has no waypoints, so there is no way to calculate it with another one
		if (tour.mode !== "IMPORTED") {
			// the saved route does not tell where its waypoints are
			const { waypoints: saved, mode: savedMode, profile: savedProfile } = tour;
			const calculated = await calculateRoute({ waypoints: saved, mode: savedMode, profile: savedProfile }, current.signal);
			if (!current.signal.aborted) {
				const distances = cumulativeDistances(calculated.coordinates);
				detours.show(shown.coordinates, detoursOf(tour, { ...calculated, distances }));
			}
			return;
		}
	} catch {
		// how far away they are is known anyway
	}
	if (!current.signal.aborted) {
		poiSearch.setDetours(new Map(places.map(({ id, lon, lat }) => {
			const meters = project([lon, lat], shown).distance;
			return [id, `${meters < 1000 ? formatMeters(meters) : formatKilometers(meters)} entfernt`];
		})));
	}
}

/** The next waypoint may already be held when the route arrives. */
function replacePreview() {
	const next = held;
	held = null;
	if (next) {
		showPreview(next);
	} else {
		preview.remove();
	}
}

/** Has to be called after every change of the waypoints, the mode or the profile. */
function waypointsChanged() {
	// the route is not visible while looking for suggestions, so there is nothing to undo
	if (!suggesting()) {
		steps.record(routeState());
	}
	return updateRoute();
}

function showHistory() {
	// appears with the first change, and stays because that can be redone after it has been undone
	historyButtons.hidden = suggesting() || !(steps.canUndo() || steps.canRedo());
	undoButton.disabled = !steps.canUndo();
	redoButton.disabled = !steps.canRedo();
	resetButton.disabled = !steps.canReset();
	// a new route has no saved state
	resetButton.hidden = !tourId;
}

/** Neither while something is dragged, nor while the route is not visible, loaded or saved. */
const canChangeStep = () => views.plannerVisible() && !suggesting() && !saving && !panel.inert && !$("#leave").open
	&& !routeMap.isMarkerHeld() && !waypointList.classList.contains("is-sorting");

function undo() {
	if (canChangeStep() && steps.canUndo()) {
		steps.undo();
		restoreStep();
	}
}

function redo() {
	if (canChangeStep() && steps.canRedo()) {
		steps.redo();
		restoreStep();
	}
}

function reset() {
	if (canChangeStep() && steps.canReset()) {
		steps.reset();
		restoreStep();
	}
}

function restoreStep() {
	const { state } = steps.current();
	waypoints = [...state.waypoints];
	pois = state.pois;
	if (!waypoints.includes(marked)) {
		marked = null;
	}
	settings.elements.mode.value = state.mode;
	routeMode = state.mode;
	if (state.profile !== bikeProfile()) {
		selectBikeProfile(state.profile);
		suggestions.clear();
	}
	updateRoute();
}

/** Shows the route of the current step, which is only calculated if that has not been done before. */
async function updateRoute() {
	calculation?.abort();
	held = null;
	// what is visible stays until the route arrives
	preview.finish();
	const current = new AbortController();
	calculation = current;
	routeHandle.hide();
	showError("");
	showSaveError("");
	panel.dataset.loading = "";
	showPois();
	if (waypoints.length < 2 || suggesting()) {
		delete panel.dataset.loading;
		showRoute(null);
		showDetours();
		preview.remove();
		renderWaypoints();
		return;
	}
	const step = steps.current();
	if (step.route) {
		delete panel.dataset.loading;
		showRoute(step.route);
		showDetours();
		preview.remove();
		renderWaypoints();
		return;
	}
	renderWaypoints();
	try {
		const result = await calculateRoute(
			{ waypoints, mode: mode(), profile: bikeProfile() },
			current.signal,
		);
		if (current.signal.aborted) {
			return;
		}
		step.route = result;
		showRoute(result);
	} catch (error) {
		if (error.name === "AbortError") {
			return;
		}
		showRoute(null);
		showError(error.message);
	}
	delete panel.dataset.loading;
	showDetours();
	replacePreview();
	showDistances();
}

const unnamedWaypoint = ({ lng, lat }) => ({ lon: lng, lat, label: null, poiId: null });

function addWaypoint(position) {
	waypoints.push(unnamedWaypoint(position));
	waypointsChanged();
}

/** The planned route, or null if there is none or it does not belong to the current waypoints yet. */
function editableRoute() {
	const editable = views.plannerVisible() && !suggesting() && !saving && !("loading" in panel.dataset);
	return editable && route?.waypointDistances ? route : null;
}

function insertWaypoint(waypoint, distanceFromStart) {
	waypoints.splice(insertionIndex(stops(), route, distanceFromStart), 0, waypoint);
	waypointsChanged();
}

/** Between the two waypoints where a straight way through the position is the shortest detour. */
function insertionIndexWithoutRoute(position) {
	const places = waypoints.map(({ lon, lat }) => [lon, lat]);
	if (returnsToStart(mode()) && places.length > 1) {
		places.push(places[0]);
	}
	let index = places.length;
	let shortest = Infinity;
	for (let i = 1; i < places.length; i++) {
		const [before, after] = [places[i - 1], places[i]];
		const detour = distance(before, position) + distance(position, after) - distance(before, after);
		if (detour < shortest) {
			shortest = detour;
			index = i;
		}
	}
	return index;
}

/** While the route is saved or loaded a change would be lost. */
const canChangePois = () => views.plannerVisible() && !saving && !panel.inert;

/** Where the place belongs between the waypoints. */
function poiIndex({ lon, lat }) {
	const current = editableRoute();
	return current
		? insertionIndex(stops(), current, project([lon, lat], current).distanceFromStart)
		: insertionIndexWithoutRoute([lon, lat]);
}

/** The place becomes a waypoint, so it does not have to be remembered any longer. */
function insertPoi(poi) {
	if (!canChangePois()) {
		return;
	}
	waypoints.splice(poiIndex(poi), 0, { lon: poi.lon, lat: poi.lat, label: null, poiId: poi.id });
	waypointPois.set(poi.id, storedPoi(poi));
	pois = pois.filter(({ id }) => id !== poi.id);
	waypointsChanged();
}

/** Without what depends on the route. */
const storedPoi = ({ id, type, name, openingHours, website, lon, lat }) => ({ id, type, name, openingHours, website, lon, lat });

function rememberPoi(poi) {
	changePois([...pois, storedPoi(poi)]);
}

function forgetPoi(poi) {
	changePois(pois.filter(({ id }) => id !== poi.id));
}

/** The route stays the same. */
function changePois(changed) {
	if (canChangePois()) {
		pois = changed;
		steps.record(routeState(), steps.current().route);
		showPois();
	}
}

function showPois() {
	poiSearch.setRemembered(suggesting() ? [] : pois);
	showDetours();
}

settings.addEventListener("change", (event) => {
	showProfileChoice();
	if (event.target.name === "mode") {
		modeChanged();
	} else {
		suggestions.clear();
		waypointsChanged();
	}
});
settings.addEventListener("submit", (event) => event.preventDefault());

const isMac = /Mac/.test(navigator.platform);
undoButton.title = `Rückgängig (${isMac ? "⌘Z" : "Strg+Z"})`;
redoButton.title = `Wiederholen (${isMac ? "⇧⌘Z" : "Strg+Umschalt+Z"})`;
undoButton.addEventListener("click", undo);
redoButton.addEventListener("click", redo);
resetButton.addEventListener("click", reset);
document.addEventListener("keydown", (event) => {
	const key = event.key.toLowerCase();
	const redoing = (key === "z" && event.shiftKey) || (key === "y" && event.ctrlKey);
	// text fields have their own history
	const inTextField = event.target.matches("input:not([type=radio], [type=checkbox])");
	if (!(event.metaKey || event.ctrlKey) || event.altKey || !(key === "z" || redoing) || inTextField || !views.plannerVisible()) {
		return;
	}
	event.preventDefault();
	if (redoing) {
		redo();
	} else {
		undo();
	}
});

makeSortable(waypointList, ".stop--sortable", moveWaypoint);
$("#clear").addEventListener("click", () => {
	waypoints = [];
	waypointsChanged();
});

async function storeTour(name) {
	const tour = editedTour(name);
	const edited = tourId;
	const saved = openings;
	// changes made from now on would be lost
	panel.inert = true;
	try {
		const { id } = edited ? await updateTour(edited, tour) : await createTour(tour);
		return saved === openings ? String(id) : null;
	} finally {
		if (saved === openings) {
			panel.inert = false;
		}
	}
}

/** Saves the route. The result is the id of the tour, or null if the planner has been left in the meantime. */
function save(name) {
	saving ??= storeTour(name).finally(() => {
		saving = null;
	});
	return saving;
}

saveForm.addEventListener("submit", async (event) => {
	event.preventDefault();
	showSaveError("");
	try {
		const id = await save(enteredName());
		if (id) {
			views.tourSaved(id);
		}
	} catch (error) {
		showSaveError(error.message);
	}
});

/** Opens a saved tour, or starts a new route if there is no id. The settings stay for a new route. */
async function open(id) {
	const opening = ++openings;
	calculation?.abort();
	held = null;
	preview.remove();
	suggestions.clear();
	tourId = null;
	waypoints = [];
	pois = [];
	marked = null;
	steps.start(routeState());
	let tour = null;
	let problem = "";
	if (id) {
		panel.inert = true;
		try {
			tour = await loadTour(id);
		} catch (error) {
			problem = error.message;
		}
		if (opening !== openings) {
			return;
		}
	}
	panel.inert = false;
	tourId = tour ? id : null;
	waypoints = tour?.waypoints ?? [];
	pois = tour?.pois ?? [];
	waypointPois = poisById(tour?.waypointPois);
	saveForm.elements.name.value = tour?.name ?? "";
	$("#cancel").href = tour ? `/touren/${id}` : "/touren";
	if (tour) {
		settings.elements.mode.value = tour.mode;
	}
	if (tour) {
		selectBikeProfile(tour.profile);
	} else {
		// browsers may restore the previous choice when the page is reloaded
		showProfileChoice();
	}
	steps.start(routeState());
	modeChanged();
	savedState = tour && editorState();
	if (tour) {
		showRoute(tour);
		showDistances();
		routeMap.fit(tour.coordinates);
	}
	showError(problem);
}

/** Removes everything that belongs to planning from the map. Whatever has not been saved is discarded. */
function close() {
	openings++;
	panel.inert = false;
	tourId = null;
	waypoints = [];
	pois = [];
	marked = null;
	steps.start(routeState());
	suggestions.clear();
	suggestions.setActive(false);
	waypointsChanged();
}

/** Less than two waypoints are not a route yet, so there is nothing to lose. */
function hasUnsavedChanges() {
	return waypoints.length > 1 && editorState() !== savedState;
}

const views = setupViews({
	routeMap,
	planner: { open, close, save, hasUnsavedChanges, name: enteredName },
	showTour(tour, animate) {
		detail.show(null);
		drawRoute(tour);
		detail.show(route);
		showTourPois(tour);
		showTourStops(tour);
		showStops(tour?.waypoints ?? [], poisById(tour?.waypointPois), ({ lon, lat }) => project([lon, lat], route).distanceFromStart);
		if (tour) {
			routeMap.fit(tour.coordinates, { animate });
		}
	},
	showImport,
	deselectPlace: detail.deselect,
	recordingsChanged: reloadHeatmap,
});

// how long the colors blend depends on the zoom
routeMap.map.on("zoomend", () => {
	if (previewingImport || (views.plannerVisible() && !held)) {
		drawSlopes();
	}
});

routeMap.map.on("click", (event) => {
	// the click only deselects the place
	if (poiSearch.deselect()) {
		return;
	}
	if (saving || !views.plannerVisible()) {
		return;
	}
	if (suggesting()) {
		suggestions.clickMap(event);
	} else {
		addWaypoint(event.lngLat.wrap());
	}
});
