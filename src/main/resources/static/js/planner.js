import { calculateRoute, createDraft, createTour, loadRecording, loadTour, updateTour } from "./api.js";
import { setupBaseMap, setupLayerList } from "./base-map.js";
import { dayParts, daysOf, isNight } from "./days.js";
import { createDetours, detoursOf } from "./detours.js";
import { createElevationProfile } from "./elevation-profile.js";
import { formatAscent, formatDuration, formatKilometers, formatMeters } from "./format.js";
import { setupGarminSync } from "./garmin-sync.js";
import { setupHeatmap } from "./heatmap.js";
import { createHistory } from "./history.js";
import { REMOVE_ICON } from "./icons.js";
import { describeClimb } from "./import-preview.js";
import { createHighlights } from "./highlights.js";
import { createLineLabels } from "./line-labels.js";
import { cumulativeDistances, distance, indexAt, part, project } from "./line.js";
import { createPictures } from "./pictures.js";
import { createPoiSearch, iconOf, isLodging, nameOf, titleOf } from "./pois.js";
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
import { createTripDays, nightRange } from "./trip-days.js";
import { createTripLodgings } from "./trip-lodgings.js";
import { createTrips } from "./trips.js";
import { setupViews } from "./views.js";

const $ = (selector) => document.querySelector(selector);
/** From here on a highlight is no longer where the waypoint is. The server uses the same one. */
const MOVED_METERS = 1;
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
/** The line that a new route has been made from, if there is one. */
let original = [];
/** Whether the route along this line is still calculated. */
let following = false;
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
/** Whether a trip is still looked for, instead of refining one. */
let choosingTrip = false;
/** What was wanted for each day of the trip, null if that is not known. */
let limits = null;
/** The speed that was entered for this route, null for the usual one of the bike. */
let ownSpeed = null;
/** The index of the day that is looked at, or null for the whole trip. */
let selectedDay = null;
/** The new lodging while a night is dragged in the elevation profile. */
let nightTarget = null;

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
	onDragNight: dragNight,
	onMoveNight: dropNight,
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
	canPlan: () => views.plannerVisible(), actionsFor: (poi) => highlights.actionsFor(poi),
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
const highlights = createHighlights(routeMap, {
	show: poiSearch.setHighlights, select: ({ id }) => poiSearch.show(id), onChange: updateHighlights,
});
const detail = createTourDetail(routeMap, profile, $("#tours"));

const mode = () => settings.elements.mode.value;
const editedTour = (name) => ({
	name, mode: routeMode, profile: bikeProfile(), waypoints, pois: pois.filter((poi) => !isHighlight(poi)),
	highlights: pois.filter(isHighlight).map(({ id }) => id), limits: routeMode === "MULTI_DAY" ? limits : null, speed: ownSpeed,
	waypointPois: [...new Set(waypoints.map(({ poiId }) => poiId))].filter((id) => waypointPois.has(id)).map((id) => waypointPois.get(id))
		.filter((poi) => !isHighlight(poi)),
});
/** Highlights are stored on their own, a tour only refers to them. */
const isHighlight = ({ type }) => type === "HIGHLIGHT";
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
	waypoints: [...waypoints], pois, mode: searching() ? routeMode : mode(), profile: bikeProfile(), limits,
});

const speed = setupSpeed(() => settings.elements.bike.value, {
	onInput: showDuration,
	onChange(entered) {
		ownSpeed = entered;
	},
});

/** Whether round trips or trips are looked for, instead of planning a route. */
const searching = () => mode() === "SUGGESTIONS" || (mode() === "MULTI_DAY" && choosingTrip);
const planningTrip = () => mode() === "MULTI_DAY" && !choosingTrip;
const suggestions = createSuggestions(routeMap, bikeProfile, (suggestion, supply) => {
	settings.elements.mode.value = "ROUND_TRIP";
	const applied = [...suggestion.waypoints];
	waypoints = applied;
	suggestion.supply?.stops.forEach((poi) => waypointPois.set(poi.id, storedPoi(poi)));
	modeChanged().then(() => {
		// something else may have been opened or changed in the meantime
		if (!route || searching() || waypoints !== applied) {
			return;
		}
		routeMap.fit(route.coordinates);
		if (supply) {
			poiSearch.search("Verpflegung", supply);
		}
	});
});

const trips = createTrips(routeMap, bikeProfile, {
	onApply(variant, criteria) {
		const applied = [...variant.waypoints];
		waypoints = applied;
		limits = criteria.limits;
		tripLodgings.setOptions(criteria.lodging);
		variant.places.forEach((poi) => waypointPois.set(poi.id, storedPoi(poi)));
		planTrip().then(() => {
			// something else may have been opened or changed in the meantime
			if (route && !searching() && waypoints === applied) {
				routeMap.fit(route.coordinates);
			}
		});
	},
	onReturn: planTrip,
});
const tripLodgings = createTripLodgings(() => renderDays());
const tripDays = createTripDays($("#trip-days"), tripLodgings, {
	onSelect: selectDay,
	onMoveNight: moveNight,
	onNights(changed) {
		waypoints = waypoints.map((waypoint, index) => (changed.has(index) ? { ...waypoint, nights: changed.get(index) } : waypoint));
		waypointsChanged();
	},
	onRemove: removeWaypoint,
	onHover: (poi) => showPosition(poi && [poi.lon, poi.lat]),
	onMark: mark,
});
const dayLabels = createLineLabels(routeMap);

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

const hasNights = () => waypoints.some((_, index) => isNight(waypoints, index));

/** Shows the days of the current waypoints. */
function planTrip() {
	settings.elements.mode.value = "MULTI_DAY";
	choosingTrip = false;
	selectedDay = null;
	return modeChanged();
}

/** Either the suggestions or the current route are visible. */
function modeChanged() {
	if (!searching()) {
		routeMode = mode();
	}
	suggestions.setActive(mode() === "SUGGESTIONS", waypoints[0]);
	trips.setActive(mode() === "MULTI_DAY" && choosingTrip, {
		start: waypoints[0], destination: waypoints.length > 1 && !returnsToStart(routeMode) ? waypoints.at(-1) : null,
		planned: routeMode === "MULTI_DAY" && waypoints.length > 1,
	});
	$("#stops").hidden = searching() || planningTrip();
	$("#trip-days").hidden = !planningTrip();
	showOriginal();
	showHistory();
	return waypointsChanged();
}

function showProfileChoice() {
	settings.querySelectorAll("[data-bike]").forEach((choice) => {
		choice.hidden = choice.dataset.bike !== settings.elements.bike.value;
	});
	speed.show(ownSpeed);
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

const NIGHT_ICON = "🌙";

/** The waypoints of a trip do not have numbers, because the days have them. */
function waypointSymbol(index, stops = waypoints, isTrip = planningTrip()) {
	if (index === 0) {
		return "S";
	}
	if (!isTrip) {
		return String(index);
	}
	if (index === stops.length - 1) {
		return "Z";
	}
	return isNight(stops, index) ? NIGHT_ICON : "";
}

function stopName(index, stops = waypoints, isTrip = planningTrip()) {
	if (index === 0) {
		return "Start";
	}
	if (!isTrip) {
		return `Wegpunkt ${index}`;
	}
	if (index === stops.length - 1) {
		return "Ziel";
	}
	return isNight(stops, index) ? "Übernachtung" : "Zwischenhalt";
}

/**
 * The pin of a waypoint that is a place: what it is, with the number of the waypoint as a badge. During a trip only
 * several nights are worth one.
 */
function createPoiPin(poi, index, stops = waypoints, isTrip = planningTrip()) {
	const pin = element("div", "marker marker--poi marker--stop", iconOf(poi));
	if (!isTrip) {
		pin.dataset.badge = waypointSymbol(index, stops, isTrip);
	} else if (stops[index].nights > 1) {
		pin.dataset.badge = `${stops[index].nights}×`;
	}
	pin.classList.toggle("marker--night", isTrip && isNight(stops, index));
	pin.tabIndex = 0;
	pin.setAttribute("role", "button");
	pin.setAttribute("aria-label", `${titleOf(poi)}, ${stopName(index, stops, isTrip)}`);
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
			const pin = createPoiPin(poi, index, tour.waypoints, tour.mode === "MULTI_DAY");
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
	if (planningTrip()) {
		return stopName(index);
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
	panel.querySelectorAll("[data-mark-waypoint]").forEach((name) => {
		name.setAttribute("aria-pressed", waypoints[name.dataset.markWaypoint] === marked);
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

function removeWaypoint(index) {
	waypoints.splice(index, 1);
	waypointsChanged();
}

/** The pin of a waypoint while planning. Those that only lead the route of a trip are small. */
function createWaypointPin(index) {
	const poi = waypointPois.get(waypoints[index].poiId);
	const symbol = waypointSymbol(index);
	const pin = poi ? createPoiPin(poi, index) : element("div", `marker${symbol ? "" : " marker--via"}`, symbol);
	const day = planningTrip() && selectedDay !== null ? daysOf(waypoints)[selectedDay] : null;
	pin.classList.toggle("marker--faded", Boolean(day) && (index < day.first || index > day.last));
	return pin;
}

function renderWaypoints() {
	markers.forEach((marker) => marker.remove());
	markers = [];
	if (searching()) {
		return;
	}
	markers = waypoints.map((waypoint, index) => {
		const pin = createWaypointPin(index);
		pin.title = waypointName(index);
		pin.addEventListener("click", (event) => event.stopPropagation());
		const marker = routeMap.addMarker(pin, [waypoint.lon, waypoint.lat], { draggable: true });
		// a moved waypoint is no longer the named place, but the trip still stays there
		const movedWaypoint = () => ({ ...unnamedWaypoint(marker.getLngLat().wrap()), ...(waypoint.nights && { nights: waypoint.nights }) });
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

	if (planningTrip()) {
		waypointList.replaceChildren();
		renderDays();
		return;
	}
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
	item.dataset.waypoint = index;
	const day = planningTrip() ? daysOf(waypoints)[selectedDay] : null;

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
		// during a trip a waypoint stays between its nights
		if (day ? to > day.first && to < day.last : waypoints[to]) {
			moveWaypoint(index, to);
			panel.querySelector(`[data-waypoint="${to}"] .stop__handle`).focus();
		}
	});

	const label = element("button", "stop__name", name);
	label.type = "button";
	label.title = name;
	label.dataset.markWaypoint = index;
	label.setAttribute("aria-pressed", waypoints[index] === marked);
	label.addEventListener("click", () => mark(index));

	const remove = element("button", "icon-button");
	remove.innerHTML = REMOVE_ICON;
	remove.type = "button";
	remove.dataset.noDrag = "";
	remove.setAttribute("aria-label", `${name} entfernen`);
	remove.addEventListener("click", () => removeWaypoint(index));

	for (const event of ["mouseenter", "focusin"]) {
		item.addEventListener(event, () => highlightMarkers(index));
	}
	for (const event of ["mouseleave", "focusout"]) {
		item.addEventListener(event, () => highlightMarkers());
	}
	const poi = day && waypointPois.get(waypoints[index].poiId);
	const symbol = element("span", `stop__symbol${poi ? " stop__symbol--poi" : ""}`, poi ? iconOf(poi) : waypointSymbol(index));
	symbol.classList.toggle("stop__symbol--via", !symbol.textContent);
	item.append(handle, symbol, label,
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

/** The waypoints between the start and the end of the selected day. */
function createDayStops({ first, last }) {
	const list = element("ol", "stops");
	for (let index = first + 1; index < last; index++) {
		const item = createStop(index);
		const meters = route?.waypointDistances?.[index] - route?.waypointDistances?.[first];
		item.querySelector(".stop__distance").textContent = Number.isNaN(meters) ? "" : formatKilometers(meters);
		list.append(item);
	}
	// the figures may have arrived while a waypoint was dragged
	makeSortable(list, ".stop--sortable", (from, to) => moveWaypoint(first + 1 + from, first + 1 + to), () => renderDays());
	return list;
}

/** Shows the days in the panel. While a waypoint is dragged they stay as they are. */
function renderDays() {
	if (!planningTrip() || panel.querySelector(".is-sorting")) {
		return;
	}
	$("#trip-other").textContent = trips.hasVariants() ? "Andere Variante" : "Neu berechnen";
	tripDays.render({
		days: daysOf(waypoints, route), waypoints, selected: selectedDay, limits, speed: speed.value(), marked,
		nameAt: waypointName, poiAt: (index) => waypointPois.get(waypoints[index].poiId),
		iconAt: (index) => (waypointPois.has(waypoints[index].poiId) ? iconOf(waypointPois.get(waypoints[index].poiId)) : NIGHT_ICON),
		createStops: createDayStops,
	});
	showNights();
}

/** Looks at one day, or with null at the whole trip. */
function selectDay(index) {
	selectedDay = index;
	drawSlopes();
	renderWaypoints();
	markClimbs();
	const day = shownDays()[index ?? -1];
	routeMap.fit(day ? part(route, day.from, day.to) : route?.coordinates ?? [], { animate: true });
}

/** The days of the planned trip, as far as it is known where they are on the route. */
function shownDays() {
	if (!planningTrip() || !route) {
		return [];
	}
	const days = daysOf(waypoints, route);
	if (days[0]?.from !== undefined) {
		return days;
	}
	// a saved route tells about its days, but not where its waypoints are
	return route.days?.length === days.length
		? days.map((day, index) => ({ ...day, from: route.days[index].fromMeters, to: route.days[index].toMeters })) : [];
}

/** The lodging takes the place of the one at the waypoint. It may be on the other side of the waypoints next to it. */
function moveNight(index, poi) {
	const current = editableRoute();
	if (!current) {
		return;
	}
	const { distanceFromStart } = project([poi.lon, poi.lat], current);
	const others = waypoints.toSpliced(index, 1);
	const distances = current.waypointDistances.toSpliced(index, 1);
	const next = distances.findIndex((meters, i) => i > 0 && meters > distanceFromStart);
	waypointPois.set(poi.id, storedPoi(poi));
	waypoints = others.toSpliced(next === -1 ? others.length - 1 : next, 0,
		{ lon: poi.lon, lat: poi.lat, label: null, poiId: poi.id, nights: waypoints[index].nights });
	waypointsChanged();
}

/** The day that ends at the waypoint with this id in the elevation profile. */
const dayBefore = (id) => shownDays().find(({ last }) => last === stopIndex(id));

/** Tells which lodging is next to where a night has been dragged. */
function dragNight(id, meters) {
	nightTarget = null;
	const day = dayBefore(id);
	if (meters === null || !day || !editableRoute()) {
		showPosition(null);
		return null;
	}
	const days = shownDays();
	const poi = tripLodgings.nearest(meters, ...nightRange(days, day.index));
	if (!poi) {
		showPosition(null);
		return null;
	}
	nightTarget = poi;
	showPosition([poi.lon, poi.lat]);
	const next = days[day.index + 1];
	const describe = ({ number }, from, to) =>
		`Tag ${number}: etwa ${Math.round((to - from) / 1000)} km, ${formatAscent(tripLodgings.ascentBetween(from, to))}`;
	const { distanceFromStart } = poi;
	return {
		distanceFromStart,
		text: `${nameOf(poi)} · ${describe(day, day.from, distanceFromStart)} · ${describe(next, distanceFromStart, next.to)}`,
	};
}

/** Moves a night to where it has been dragged, or to the next lodging in the direction. */
function dropNight(id, direction) {
	const day = dayBefore(id);
	const poi = direction && day ? tripLodgings.next(day.to, direction, ...nightRange(shownDays(), day.index)) : nightTarget;
	nightTarget = null;
	showPosition(null);
	if (day && poi) {
		moveNight(day.last, poi);
	}
}

/** Shows the days on the map and in the elevation profile. */
function showNights() {
	const days = shownDays();
	dayLabels.show(days.map((day) => ({
		coordinates: part(route, day.from, day.to), color: day.color, textColor: day.textColor, strong: day.index === selectedDay,
		text: `Tag ${day.number}: ${Math.round((day.to - day.from) / 1000)} km`,
		onClick: () => selectDay(day.index === selectedDay ? null : day.index),
	})));
	profile.setDays(days.map(({ index, from, to, number, color }) => ({
		from, to, name: `Tag ${number}`, color, faded: selectedDay !== null && index !== selectedDay,
	})));
}

/** Shows the route in the color of its slopes, or that of its days. */
function drawSlopes() {
	const days = shownDays();
	if (days.length > 0) {
		$("#slopes").hidden = selectedDay === null || (route.slopes ?? []).length === 0;
		routeMap.setRouteParts(dayParts(route, days, selectedDay, routeMap.metersPerPixel()));
		return;
	}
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
function showStops(stops, places, distanceOf, isTrip) {
	stopPlaces = {};
	stops.forEach((stop, index) => {
		const poi = places.get(stop.poiId);
		const night = isTrip && isNight(stops, index);
		if (poi || stop.label || night) {
			stopPlaces[index] = {
				id: `${STOP_ID}${index}`, icon: poi ? iconOf(poi) : waypointSymbol(index, stops, isTrip), isNumber: !poi && !night,
				night, movable: night && views.plannerVisible(),
				label: [poi ? titleOf(poi) : stop.label, stopName(index, stops, isTrip)].filter(Boolean).join(", "),
				distanceFromStart: distanceOf(stop, index),
			};
		}
	});
	profile.setStops(Object.values(stopPlaces));
}

/** Marks the climbs of the route in its elevation profile. */
function markClimbs() {
	// those of a whole trip are too many
	const days = shownDays();
	const day = days[selectedDay ?? -1];
	const isVisible = ({ fromMeters }) => days.length === 0 || (day && fromMeters >= day.from && fromMeters < day.to);
	profile.setPlaces((route?.climbs ?? []).filter(isVisible).map(({ fromMeters, toMeters }) => ({ from: fromMeters, to: toMeters })), []);
}

/** Shows a file that has not been imported yet like a planned route, or removes it with null. */
function showImport(file) {
	if (!file && !previewingImport) {
		return;
	}
	previewingImport = Boolean(file);
	drawRoute(file);
	drawSlopes();
	poiSearch.setReadOnly(file ? [...file.pois, ...file.highlights] : [], route, $("#import-places-list"));
	if (file) {
		markClimbs();
		routeMap.fit(route.coordinates, { animate: true });
	}
}

/** Where the route takes the same way it covers this line. */
function showOriginal() {
	const visible = following || (original.length > 0 && !searching());
	routeMap.setOriginal(visible ? original : [], following);
	$("#original").hidden = !visible;
	$("#original-text").textContent = following ? "Die Route wird entlang der Strecke berechnet …"
		: "Die graue Linie ist die ursprüngliche Strecke. Wo du sie siehst, verläuft die neue Route anders.";
}

/** Shows the line while the route along it is calculated, which takes some seconds. */
async function showSource(source, opening) {
	const id = source.split("/").at(-1);
	const { coordinates } = await (source.startsWith("/touren/") ? loadTour(id) : loadRecording(id));
	if (opening === openings && original.length === 0 && following) {
		original = coordinates;
		showOriginal();
		routeMap.fit(original);
	}
}

/** Shows the route that is being planned. */
function showRoute(newRoute) {
	drawRoute(newRoute);
	drawSlopes();
	poiSearch.setRoute(route);
	tripLodgings.setRoute(planningTrip() && route?.waypointDistances ? route : null);
	summary.hidden = !route;
	if (!route) {
		showNights();
		return;
	}
	markClimbs();
	// a saved route does not tell where its waypoints are until it is calculated again
	if (route.waypointDistances) {
		showStops(waypoints, waypointPois, (_, index) => route.waypointDistances[index], planningTrip());
	}
	$("#distance").textContent = formatKilometers(route.distanceMeters);
	$("#ascent").textContent = formatAscent(route.ascentMeters);
	$("#climb-row").hidden = !route.steepest;
	$("#climb").textContent = describeClimb(route.steepest) ?? "";
	showDuration();
	showNights();
}

function showDuration() {
	renderDays();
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
	const days = shownDays();
	routeMap.setRouteParts(ends.slice(1).map((end, leg) => {
		const day = days.find(({ first, last }) => leg >= first && leg < last);
		return {
			coordinates: route.coordinates.slice(ends[leg], end + 1),
			faded: legs.includes(leg) || (selectedDay !== null && day && day.index !== selectedDay),
			...(day ? { color: day.color } : { slope: 0 }),
		};
	}));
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
	detours.show(route?.coordinates ?? [], !route?.waypointDistances || searching() ? []
		: detoursOf({ ...stops(), profile: bikeProfile(), pois }, route));
}

/** Shows the remembered places and highlights of a saved tour or ride, but they can not be changed. Null removes them. */
async function showTourPois(tour) {
	tourDetours?.abort();
	const current = new AbortController();
	tourDetours = current;
	const places = [...(tour?.pois ?? []), ...(tour?.highlights ?? [])];
	// rides have no mode
	const planned = Boolean(tour?.mode) && tour.mode !== "IMPORTED";
	detours.show([], []);
	// those of an imported route have never been chosen
	poiSearch.setReadOnly(places, route, $("#tour-pois"), planned ? true : undefined);
	if (places.length === 0) {
		return;
	}
	const shown = route;
	try {
		// an imported route has no waypoints, so there is no way to calculate it with another one
		if (planned) {
			// the saved route does not tell where its waypoints are
			const { waypoints: saved, mode: savedMode, profile: savedProfile } = tour;
			const calculated = await calculateRoute({ waypoints: saved, mode: savedMode, profile: savedProfile }, current.signal);
			if (!current.signal.aborted) {
				const distances = cumulativeDistances(calculated.coordinates);
				detours.show(shown.coordinates, detoursOf({ ...tour, pois: places }, { ...calculated, distances }));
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
	if (!searching()) {
		steps.record(routeState());
	}
	return updateRoute();
}

function showHistory() {
	// appears with the first route, or the first change of a saved one, and stays because that can be redone after it has been undone
	historyButtons.hidden = searching() || !(steps.canUndo() || steps.canRedo());
	undoButton.disabled = !steps.canUndo();
	redoButton.disabled = !steps.canRedo();
	resetButton.disabled = !steps.canReset();
	// a new route has no saved state
	resetButton.hidden = !tourId;
}

/** Neither while something is dragged, nor while the route is not visible, loaded or saved. */
const canChangeStep = () => views.plannerVisible() && !searching() && !saving && !panel.inert && !$("#leave").open
	&& !routeMap.isMarkerHeld() && !panel.querySelector(".is-sorting");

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
	limits = state.limits;
	choosingTrip = false;
	if (state.profile !== bikeProfile()) {
		if (!state.profile.startsWith(settings.elements.bike.value)) {
			// it was entered for the other bike
			ownSpeed = null;
		}
		selectBikeProfile(state.profile);
		suggestions.clear();
		trips.clear();
	}
	$("#stops").hidden = planningTrip();
	$("#trip-days").hidden = !planningTrip();
	updateRoute();
}

/** Shows the route of the current step, which is only calculated if that has not been done before. */
async function updateRoute() {
	calculation?.abort();
	held = null;
	if (selectedDay !== null && (!planningTrip() || selectedDay >= daysOf(waypoints).length)) {
		selectedDay = null;
	}
	// what is visible stays until the route arrives
	preview.finish();
	const current = new AbortController();
	calculation = current;
	routeHandle.hide();
	showError("");
	showSaveError("");
	panel.dataset.loading = "";
	showPois();
	showMovedHighlights();
	if (waypoints.length < 2 || searching()) {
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
	const waypoint = unnamedWaypoint(position);
	if (planningTrip() && waypoints.length > 1) {
		// a trip already has a destination
		waypoints.splice(poiIndex(waypoint), 0, waypoint);
	} else {
		waypoints.push(waypoint);
	}
	waypointsChanged();
}

/** The planned route, or null if there is none or it does not belong to the current waypoints yet. */
function editableRoute() {
	const editable = views.plannerVisible() && !searching() && !saving && !("loading" in panel.dataset);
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
	waypoints.splice(poiIndex(poi), 0,
		{
			// a highlight may be deleted, then its name is still known
			lon: poi.lon, lat: poi.lat, label: isHighlight(poi) ? poi.name.slice(0, 200) : null, poiId: poi.id,
			...(planningTrip() && isLodging(poi) && { nights: 1 }),
		});
	waypointPois.set(poi.id, storedPoi(poi));
	pois = pois.filter(({ id }) => id !== poi.id);
	waypointsChanged();
}

/** Without what depends on the route. */
const storedPoi = ({ id, type, name, openingHours, website, lon, lat, description, poiType, archived, pictures, fromOthers, creator }) => ({
	id, type, name, openingHours, website, lon, lat,
	...(type === "HIGHLIGHT" && { description, poiType, archived, pictures, fromOthers, creator }),
});

/** The route keeps the current state of its highlights. */
function updateHighlights(all) {
	const current = new Map(all.map((highlight) => [highlight.id, storedPoi(highlight)]));
	if (!views.plannerVisible()) {
		return;
	}
	waypointPois = new Map([...waypointPois].map(([id, poi]) => [id, current.get(id) ?? poi]));
	if (pois.some(({ id }) => current.has(id))) {
		pois = pois.map((poi) => current.get(poi.id) ?? poi);
		showPois();
	}
	showMovedHighlights();
}

/** The indexes of waypoints whose highlight is somewhere else now. */
const movedHighlights = () => waypoints.flatMap(({ poiId, lon, lat }, index) => {
	const poi = waypointPois.get(poiId);
	return poi && isHighlight(poi) && distance([lon, lat], [poi.lon, poi.lat]) > MOVED_METERS ? [index] : [];
});

/** The route does not change by itself, the user decides about that. */
function showMovedHighlights() {
	const names = searching() ? [] : [...new Set(movedHighlights().map((index) => waypointPois.get(waypoints[index].poiId).name))];
	$("#moved-highlights").hidden = names.length === 0;
	$("#moved-highlights-text").textContent = `${names.join(", ")} ${names.length === 1 ? "ist" : "sind"} umgezogen. Die Route führt noch an der alten Stelle vorbei.`;
}

$("#moved-highlights-apply").addEventListener("click", () => {
	if (!canChangePois()) {
		return;
	}
	const moved = new Set(movedHighlights());
	waypoints = waypoints.map((waypoint, index) => {
		const { lon, lat } = moved.has(index) ? waypointPois.get(waypoint.poiId) : waypoint;
		return { ...waypoint, lon, lat };
	});
	waypointsChanged();
});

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
	poiSearch.setRemembered(searching() ? [] : pois);
	showDetours();
}

settings.addEventListener("change", (event) => {
	if (event.target.name === "bike") {
		// it was entered for the other one
		ownSpeed = null;
	}
	showProfileChoice();
	if (event.target.name === "mode") {
		choosingTrip = !hasNights();
		selectedDay = null;
		modeChanged();
	} else {
		suggestions.clear();
		trips.clear();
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
	const inTextField = event.target.matches("input:not([type=radio], [type=checkbox]), textarea");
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
$("#trip-other").addEventListener("click", () => {
	choosingTrip = true;
	modeChanged();
});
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

/**
 * Opens a saved tour, or starts a new route if there is no id. It may follow a `source`, the path of an imported tour or
 * a ride. Otherwise the settings stay for a new route.
 */
async function open(id, source = null) {
	const opening = ++openings;
	calculation?.abort();
	held = null;
	preview.remove();
	suggestions.clear();
	trips.clear();
	tripLodgings.setOptions(null);
	tourId = null;
	waypoints = [];
	pois = [];
	marked = null;
	limits = null;
	ownSpeed = null;
	selectedDay = null;
	original = [];
	following = Boolean(source);
	showOriginal();
	steps.start(routeState());
	let tour = null;
	let problem = "";
	if (id || source) {
		panel.inert = true;
		if (source) {
			showRoute(null);
			renderWaypoints();
			showError("");
			// if it fails, the calculation tells why
			showSource(source, opening).catch(() => {});
		}
		try {
			tour = await (source ? createDraft(source) : loadTour(id));
		} catch (error) {
			problem = error.message;
		}
		if (opening !== openings) {
			return;
		}
	}
	panel.inert = false;
	tourId = tour ? id : null;
	const lineVisible = original.length > 0;
	original = tour?.original ?? [];
	following &&= Boolean(tour);
	waypoints = tour?.waypoints ?? [];
	pois = [...(tour?.pois ?? []), ...(tour?.highlights ?? []).map(storedPoi)];
	waypointPois = poisById(tour?.waypointPois);
	saveForm.elements.name.value = tour?.name ?? "";
	$("#cancel").href = source ?? (tour ? `/touren/${id}` : "/touren");
	limits = tour?.limits ?? null;
	ownSpeed = tour?.speed ?? null;
	choosingTrip = !tour;
	if (tour) {
		settings.elements.mode.value = tour.mode;
		selectBikeProfile(tour.profile);
	} else {
		// browsers may restore the previous choice when the page is reloaded
		showProfileChoice();
	}
	steps.start(routeState());
	const calculated = modeChanged();
	savedState = tour && editorState();
	if (source && tour) {
		// the map may have been moved since then
		if (!lineVisible) {
			routeMap.fit(original);
		}
		calculated.then(() => {
			if (opening === openings) {
				following = false;
				showOriginal();
			}
		});
	} else if (tour) {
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
	original = [];
	following = false;
	showOriginal();
	waypoints = [];
	pois = [];
	marked = null;
	limits = null;
	ownSpeed = null;
	selectedDay = null;
	steps.start(routeState());
	suggestions.clear();
	suggestions.setActive(false);
	trips.clear();
	trips.setActive(false);
	waypointsChanged();
}

/** Less than two waypoints are not a route yet, so there is nothing to lose. */
function hasUnsavedChanges() {
	return waypoints.length > 1 && editorState() !== savedState;
}

const pictures = createPictures(routeMap, $("#tours"));
const views = setupViews({
	routeMap,
	planner: { open, close, save, hasUnsavedChanges, name: enteredName },
	showTour(tour, animate) {
		detail.show(null);
		drawRoute(tour);
		detail.show(route);
		pictures.show(Boolean(tour));
		showTourPois(tour);
		showTourStops(tour);
		showStops(tour?.waypoints ?? [], poisById(tour?.waypointPois), ({ lon, lat }) => project([lon, lat], route).distanceFromStart,
			tour?.mode === "MULTI_DAY");
		if (tour) {
			routeMap.fit(tour.coordinates, { animate });
		}
	},
	showImport,
	deselectPlace: detail.deselect,
	recordingsChanged: reloadHeatmap,
	viewChanged: (view) => highlights.setOpen(view === "highlights"),
});
setupGarminSync(document.querySelector("#tours"));

// how long the colors blend depends on the zoom
routeMap.map.on("zoomend", () => {
	if (previewingImport || (views.plannerVisible() && !held)) {
		drawSlopes();
	}
});

let highlightPopup = null;
routeMap.map.on("contextmenu", (event) => {
	event.preventDefault();
	poiSearch.deselect();
	highlightPopup?.remove();
	const { lng, lat } = event.lngLat.wrap();
	const content = element("div", "poi-popup");
	const create = element("button", "button button--outline", "Highlight hier erstellen");
	create.type = "button";
	create.addEventListener("click", () => {
		highlightPopup.remove();
		highlights.create({ lon: lng, lat });
	});
	content.append(create);
	highlightPopup = routeMap.openPopup(content, [lng, lat]);
	highlightPopup.on("close", () => {
		highlightPopup = null;
	});
});
document.addEventListener("keydown", (event) => {
	if (event.key === "Escape" && highlightPopup && !event.defaultPrevented) {
		event.preventDefault();
		highlightPopup.remove();
	}
}, true);

routeMap.map.on("click", (event) => {
	// the click only closes the popup
	if (highlightPopup) {
		highlightPopup.remove();
		return;
	}
	if (highlights.clickMap(event)) {
		return;
	}
	// the click only deselects the place
	if (poiSearch.deselect()) {
		return;
	}
	if (saving || !views.plannerVisible()) {
		return;
	}
	if (mode() === "MULTI_DAY" && choosingTrip) {
		trips.clickMap(event);
	} else if (searching()) {
		suggestions.clickMap(event);
	} else {
		addWaypoint(event.lngLat.wrap());
	}
});
