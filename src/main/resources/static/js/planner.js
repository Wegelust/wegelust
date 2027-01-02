import { createAlternatives } from "./alternatives.js";
import { calculateRoute, createDraft, createTour, isTourShared, loadRecording, loadSurfaces, loadTour, updateTour } from "./api.js";
import { setupBaseMap, setupLayerList } from "./base-map.js";
import { dayParts, daysOf, isNight, plainParts } from "./days.js";
import { createDetours, detoursOf } from "./detours.js";
import { element } from "./dom.js";
import { createArrival, formatArrival, formatClock, formatDate } from "./departure.js";
import { createElevationProfile } from "./elevation-profile.js";
import { formatAscent, formatDuration, formatGradient, formatKilometers, formatMeters } from "./format.js";
import { setupGarminSync } from "./garmin-sync.js";
import { setupHeatmap } from "./heatmap.js";
import { createHistory } from "./history.js";
import { REMOVE_ICON } from "./icons.js";
import { describeClimb } from "./import-preview.js";
import { createInsertionPreview } from "./insertion-preview.js";
import { createLineLabels } from "./line-labels.js";
import { cumulativeDistances, indexAt, part, project } from "./line.js";
import { setupLocation } from "./location.js";
import { moveMarks } from "./marks.js";
import { setupPanelHeight } from "./panel-height.js";
import { createPictures } from "./pictures.js";
import { createPoiSearch, formatDistanceToRoute, iconOf, isLodging, nameOf, titleOf } from "./pois.js";
import { createMissingPlace, createPlace, editName } from "./place-rows.js";
import { setupOptions } from "./options.js";
import { createPlaceSearch, showPlaces } from "./place-search.js";
import { setupHome } from "./home.js";
import { panelMessage, watchConnection, watchReachability } from "./reachability.js";
import { setupRide } from "./ride.js";
import { createRouteHandle } from "./route-handle.js";
import { createRouteHover } from "./route-hover.js";
import { createMap } from "./route-map.js";
import { createRoutePreview } from "./route-preview.js";
import { createSearchAnimation } from "./search-animation.js";
import { createSearchStatus } from "./search-status.js";
import { createSectionDay } from "./section-day.js";
import { blendSlopes } from "./slopes.js";
import { makeSortable } from "./sortable.js";
import { setupSpeed } from "./speed.js";
import { cheapestIndex, insertionIndex, returnsToStart, stopsAround } from "./stops.js";
import { createSuggestions, suppliesOf } from "./suggestions.js";
import { createLodging } from "./lodging.js";
import { createSupply } from "./supply.js";
import { knownSurfaces, sectionsWith, showSurfaces, showTrails, trailsOf, trailsWith } from "./surfaces.js";
import { setupTooltips } from "./tooltip.js";
import { createTourDetail } from "./tour-detail.js";
import { createTripDays, excess } from "./trip-days.js";
import { createTripLodgings } from "./trip-lodgings.js";
import { createTrips } from "./trips.js";
import { setupViews } from "./views.js";

/** A route that is calculated faster does not need an animation, in milliseconds. */
const SLOW_CALCULATION = 400;

const $ = (selector) => document.querySelector(selector);
const settings = $("#settings");
const panel = $("#panel");
const errorMessage = $("#error");
const planActions = $("#plan-actions");
const figures = $("#route-figures");
const waypointList = $("#waypoints");
const hint = $("#hint");
const historyButtons = $("#history");
const undoButton = $("#undo");
const redoButton = $("#redo");
const resetButton = $("#reset");
const clickModes = $("#click-mode");
const stopSearchList = $("#stop-search");
const addStopButton = $("#add-stop");

/** The saved tour that is edited, null for a new route. */
let tourId = null;
/** Its name, empty for a new route. */
let tourName = "";
/** Counts opened tours, to ignore what belongs to a previous one. */
let openings = 0;
let waypoints = [];
/** A destination that was chosen before the start. It becomes a waypoint together with that. */
let destination = null;
/** Remembered places, which the route does not lead to. */
let pois = [];
/** The places that waypoints refer to by their id. Those of removed waypoints stay, because that can be undone. */
let waypointPois = new Map();
let route = null;
/** The selected round trip of the suggestions, or null. The elevation profile shows it instead of the route. */
let suggested = null;
/** The ids of the places that are only remembered as alternatives of the applied round trip. */
let alternatives = new Set();
/** Whether the route is a file that has not been imported yet. */
let previewingImport = false;
/** The line that a new route has been made from, if there is one. */
let original = [];
/** Whether the route along this line is still calculated. */
let following = false;
let markers = [];
/** The waypoints in the elevation profile by their index. */
let stopPlaces = {};
/** The places the saved tour that is looked at leads to, with their markers, by the index of their waypoint. */
let tourStops = new Map();
/** The waypoint that stays emphasized on the map. */
let marked = null;
let calculation = null;
/** The keys of the legs that have been calculated. The server remembers them, so only the others take time. */
const knownLegs = new Set();
/** Does again what has failed because Wegelust could not be reached. Null if there is nothing. */
let retry = null;
/** Looks for the detours of the saved tour that is looked at. */
let tourDetours = null;
/** What the preview shows while a waypoint is held, otherwise null. */
let held = null;
/** What has been saved of the edited tour, to recognize changes. */
let savedState = null;
let saving = null;
/** The mode of the current waypoints, which are kept while looking for a trip. */
let routeMode = "A_TO_B";
/** Whether a trip is still looked for, instead of refining one. */
let choosingTrip = false;
/** What was wanted for each day of the trip, null if that is not known. */
let limits = null;
/** The speed that was entered for this route, null for the usual one of the bike. */
let ownSpeed = null;
/** The index of the day that is looked at, or null for the whole trip. */
let selectedDay = null;
/** The part of the route that is selected in the elevation profile with its distances `from` and `to`, or null. */
let section = null;
/** The new lodging while a night is dragged in the elevation profile. */
let nightTarget = null;
/** The saved tour that is looked at, null while planning and for rides, which are over. */
let shownTour = null;

setupTooltips();
moveMarks();
setupOptions();
document.querySelectorAll("main.planner__panel").forEach(setupPanelHeight);

const routeMap = createMap("map", coveredByControls, document.body.dataset);
const calculationAnimation = createSearchAnimation(routeMap);
const position = element("div", "marker marker--position");
let positionMarker = null;

/** Shows a place of the route on the map, or none. */
function showPosition(lngLat) {
	positionMarker?.remove();
	positionMarker = lngLat && routeMap.addMarker(position, lngLat);
}

const profile = createElevationProfile($("#profile"), {
	canSelect: canSelectSection,
	onSelect: selectSection,
	onPlaceSelection: (center) => otherWays.placeSection(center),
	onDragNight: dragNight,
	onMoveNight: dropNight,
	onHover: (index) => showPosition(index === null ? null : (suggested ?? route).coordinates[index].slice(0, 2)),
	onHoverPoi(id) {
		if (suggested) {
			const poi = suggestedSupply(id);
			showPosition(poi && [poi.lon, poi.lat]);
			return;
		}
		const stop = stopIndex(id);
		highlightMarkers(stop);
		tourStops.forEach(({ marker }, index) => marker.getElement().classList.toggle("marker--highlighted", index === stop));
		poiSearch.hover(stop === -1 ? id : null);
	},
	onSelectPoi(id) {
		if (suggested) {
			const poi = suggestedSupply(id);
			routeMap.focus([poi.lon, poi.lat], Math.max(routeMap.map.getZoom(), 14));
			toggleSupply(poi);
			return;
		}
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
	arrivalAt: (id) => ride.describePlace(id),
});
const supply = createSupply((types, onFound) => poiSearch.setSupplies(types, onFound));
const lodging = createLodging({
	onChange: (types, onFound) => poiSearch.setLodgings(types, onFound),
	onShow: (pois) => poiSearch.showLodgings(pois),
	onDrop: (pois) => routeMap.fit(pois.map(({ lon, lat }) => [lon, lat]), { animate: true, maxZoom: 13 }),
});
const detours = createDetours(routeMap, (request) => calculateRoute(request), (descriptions) => poiSearch.setDetours(descriptions));
const preview = createRoutePreview(routeMap, (stops, signal) =>
	calculateRoute({ waypoints: stops, mode: "A_TO_B", profile: bikeProfile() }, signal));
// a click on one of the alternatives selects it
const routeHandle = createRouteHandle(routeMap, () => (otherWays.isHolding() ? null : editableRoute()), {
	onClick: () => poiSearch.deselect(),
	onMenu: openMapMenu,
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
const insertionPreview = createInsertionPreview(routeMap, (position) => {
	// otherwise a click would only deselect the place, press the handle or do something else
	if (!views.plannerVisible() || searching() || suggestions.isHolding() || otherWays.isHolding() || saving || panel.inert || poiSearch.hasSelection() || routeHandle.isVisible()) {
		return null;
	}
	const index = clickedIndex(position);
	return stopsAround({ waypoints: waypoints.toSpliced(index, 0, unnamedWaypoint(position)), mode: mode() }, index);
});
// while planning the handle already follows the pointer
createRouteHover(routeMap, () => (views.plannerVisible() ? null : route), (place) => {
	showPosition(place?.lngLat ?? null);
	profile.show(place?.distanceFromStart ?? null);
});
setupBaseMap(routeMap);
const reloadHeatmap = setupHeatmap(routeMap);
setupLayerList();
const myLocation = setupLocation(routeMap);
const { createField: createPlaceField, reload: reloadFrequentPlaces, home: findHome } = createPlaceSearch(routeMap);
const home = setupHome(createPlaceField, reloadFrequentPlaces);
const detail = createTourDetail(routeMap, profile, $("#tours"), { isPlain: () => ride.isWeather(), onSelect: () => ride.dayChanged() });
const ride = setupRide(routeMap, {
	describe: describeRide,
	isHeld: () => held !== null || routeMap.isMarkerHeld(),
	onAdvice: showArrivals,
	onView() {
		if (isPlanning()) {
			drawSlopes();
		} else {
			detail.redraw();
		}
	},
});

const mode = () => settings.elements.mode.value;
const editedTour = (name) => ({
	name, mode: routeMode, profile: bikeProfile(), waypoints, pois, limits: routeMode === "MULTI_DAY" ? limits : null, speed: ownSpeed,
	waypointPois: [...new Set(waypoints.map(({ poiId }) => poiId))].filter((id) => waypointPois.has(id)).map((id) => waypointPois.get(id)),
});
/** What tells between which waypoints a new one belongs. */
const stops = () => ({ waypoints, mode: mode() });
const editorState = () => JSON.stringify(editedTour(tourName));
/** Each kind of bike has its own choice of profiles. */
const profileChoice = () => settings.elements[`profile-${settings.elements.bike.value}`];
const bikeProfile = () => profileChoice().value;

const steps = createHistory(showHistory);
/** Also known before the views are set up, which already show the route of the first one. */
const isPlanning = () => document.body.dataset.view === "planner";
/** What can be undone. While looking for a trip the route keeps its mode. */
const routeState = () => ({
	waypoints: [...waypoints], pois, mode: searching() ? routeMode : mode(), profile: bikeProfile(), limits,
});

const speed = setupSpeed(() => settings.elements.bike.value, {
	onInput() {
		showDuration();
		rideChanged();
	},
	onChange(entered) {
		ownSpeed = entered;
	},
});

/** Whether a trip is looked for, instead of planning a route. */
const searching = () => mode() === "MULTI_DAY" && choosingTrip;
const planningTrip = () => mode() === "MULTI_DAY" && !choosingTrip;
const searchStatus = createSearchStatus();
const suggestions = createSuggestions(routeMap, bikeProfile, searchStatus, {
	wantedStops: () => supply.stops(), onDistance: (kilometers) => supply.setDistance(kilometers),
	onOpen: findStart, onHold: showHint,
	onApply: applySuggestion, onSelect: showSuggestion, onHoverSurface: highlightSurface, onHoverTrail: highlightTrail,
	isSupplyOpen: (id) => poiSearch.isOpen(id),
});

function applySuggestion(suggestion) {
	settings.elements.mode.value = "ROUND_TRIP";
	clickMode("insert").checked = true;
	const applied = [...suggestion.waypoints];
	waypoints = applied;
	const supplies = suppliesOf(suggestion);
	supplies.filter(({ isAlternative }) => !isAlternative).forEach((poi) => waypointPois.set(poi.id, storedPoi(poi)));
	// those of a round trip that was applied before do not belong to this one, and each place is either a waypoint or remembered
	const kept = pois.filter(({ id }) => !alternatives.has(id) && !supplies.some((poi) => poi.id === id));
	const added = supplies.filter(({ isAlternative }) => isAlternative).map(storedPoi);
	alternatives = new Set(added.map(({ id }) => id));
	pois = [...kept, ...added];
	modeChanged().then(() => {
		// something else may have been opened or changed in the meantime
		if (route && !searching() && waypoints === applied) {
			routeMap.fit(route.coordinates);
		}
	});
}

const otherWays = createAlternatives(routeMap, searchStatus, {
	onApply(alternative) {
		waypoints = [...alternative.waypoints];
		clickMode("insert").checked = true;
		waypointsChanged();
	},
	onClear: () => profile.clearSelection(),
	onOpenDay: () => sectionDay.show({
		waypoints, route, section, limits, ascentBetween: tripLodgings.ascentBetween, nameAt: waypointName,
	}),
	detailsOf: exceededLimits,
	onChange() {
		drawSlopes();
		showDayLabels();
		insertionPreview.refresh();
	},
});
const sectionDay = createSectionDay({
	onApply(changed, day) {
		waypoints = changed;
		selectedDay = day;
		waypointsChanged();
	},
});

/** The days of the trip that would become too long or hilly with another way. Those that already are do not matter, unless it gets worse. */
function exceededLimits({ days }) {
	const previous = shownDays();
	if (!limits || days.length !== previous.length) {
		return [];
	}
	return days.flatMap(({ number, fromMeters, toMeters, ascentMeters }, index) => {
		const meters = toMeters - fromMeters;
		const tooLong = excess(meters, limits.distanceMeters, 1000);
		const tooHilly = excess(ascentMeters, limits.ascentMeters, 1);
		return [
			...(tooLong && meters - (previous[index].to - previous[index].from) >= 1000
				? [[`Tag ${number}: ${formatKilometers(meters)}${tooLong}`, true]] : []),
			...(tooHilly && ascentMeters - previous[index].ascentMeters >= 1
				? [[`Tag ${number}: ${formatAscent(ascentMeters)}${tooHilly}`, true]] : []),
		];
	});
}

/** Its ends on the map. */
const sectionEnds = [0, 1].map(() => element("div", "marker marker--section-end"));
let sectionMarkers = [];

/** Whether a part of the route can be led somewhere else, or become a day. */
function canSelectSection() {
	return Boolean(editableRoute()) && !suggested && !panel.inert;
}

/** `isFinal` tells that it is not being dragged any longer. */
function selectSection(newSection, isFinal = true) {
	section = newSection;
	showSectionEnds();
	otherWays.setSection(section, isFinal);
	showClickModes();
	drawSlopes();
}

function showSectionEnds() {
	if (!section) {
		sectionMarkers.forEach((marker) => marker.remove());
		sectionMarkers = [];
		return;
	}
	const places = [section.from, section.to].map((meters) => part(route, meters, meters)[0].slice(0, 2));
	if (sectionMarkers.length === 0) {
		sectionMarkers = places.map((place, index) => routeMap.addMarker(sectionEnds[index], place));
	} else {
		sectionMarkers.forEach((marker, index) => marker.setLngLat(places[index]));
	}
}

/** The rest of the route steps back. While there are alternatives the section, or the whole route, is one of their lines. */
const sectionParts = () => (!section ? [] : [
	{ coordinates: part(route, 0, section.from), slope: 0, faded: true },
	...(otherWays.isComparing() ? [] : [{ coordinates: part(route, section.from, section.to), slope: 0 }]),
	{ coordinates: part(route, section.to, route.distances.at(-1)), slope: 0, faded: true },
]);

/** The same for a trip. The other ways have the same colors as the days, so these are only there without them. */
const sectionPartsOf = (days) => (otherWays.isComparing() ? sectionParts() : days.flatMap(({ from, to, color }) => [
	{ from, to: Math.min(to, section.from), faded: true },
	{ from: Math.max(from, section.from), to: Math.min(to, section.to), faded: false },
	{ from: Math.max(from, section.to), to, faded: true },
].filter((piece) => piece.to > piece.from).map((piece) => ({ coordinates: part(route, piece.from, piece.to), color, faded: piece.faded }))));

/** The supply of the selected round trip with this id, or null. */
const suggestedSupply = (id) => suppliesOf(suggested).find((poi) => poi.id === id) ?? null;

function toggleSupply(poi) {
	poiSearch.toggleInfo(poi, poi.isAlternative ? [`Alternative, ${formatDistanceToRoute(poi)}`] : []);
}

/** Shows the elevation of a suggested round trip with its supplies, or that of the route again with null. */
function showSuggestion(suggestion) {
	if (suggestion !== suggested) {
		suggested = suggestion;
		// it may tell about a supply of the previous one
		poiSearch.deselect();
		showProfile();
	}
}

const trips = createTrips(routeMap, bikeProfile, myLocation, searchStatus, createPlaceField, {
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

/** Pixels on each side of the map that are hidden behind the floating controls. */
function coveredByControls() {
	const map = $("#map").getBoundingClientRect();
	const panels = [...document.querySelectorAll(".planner__panel:not([hidden])")].map((visible) => visible.getBoundingClientRect());
	// another one may be next to it
	const panel = panels.reduce((a, b) => (b.right > a.right ? b : a));
	const chart = $("#profile");
	// where it will be, it may still be moving there
	const chartTop = chart.hidden ? map.bottom : chart.offsetTop;
	// on small screens the panel is at the bottom and as wide as the map
	const below = panel.width > map.width / 2;
	// one of them may be above the elevation profile
	const bottom = Math.min(chartTop, ...[clickModes, $("#section-dice-form"), $("#section-day-form")].filter((box) => box.checkVisibility())
		.map((box) => box.getBoundingClientRect().top));
	return {
		top: $("#navigation").getBoundingClientRect().bottom - map.top,
		right: 0,
		bottom: map.bottom - (below ? Math.min(panel.top, bottom) : bottom),
		left: below ? 0 : panel.right - map.left,
	};
}

const hasNights = () => waypoints.some((_, index) => isNight(waypoints, index));
/** Whether the trip stays overnight somewhere, for example in a tent, or a lodging is still to be found there. */
const isWithoutLodging = ({ poiId }, index) => isNight(waypoints, index) && !waypointPois.has(poiId);

/** A trip stays overnight at each lodging it leads to, also at those that were added before it became one. */
function stayAtLodgings() {
	waypoints = waypoints.map((waypoint, index) => {
		const poi = waypointPois.get(waypoint.poiId);
		const isStay = index > 0 && index < waypoints.length - 1 && poi && isLodging(poi);
		return isStay && !waypoint.nights ? { ...waypoint, nights: 1 } : waypoint;
	});
}

const isSamePlace = (a, b) => a.lon === b.lon && a.lat === b.lat;

/** Only a round trip returns to its start by itself, otherwise that is a waypoint. So the route stays the same in another mode. */
function keepWayBack(previous, next) {
	const isClosed = waypoints.length > 2 && isSamePlace(waypoints[0], waypoints.at(-1));
	if (next === "MULTI_DAY" && returnsToStart(previous) && waypoints.length > 1 && !isClosed) {
		waypoints = [...waypoints, { ...waypoints[0] }];
	} else if (returnsToStart(next) && !returnsToStart(previous) && isClosed) {
		waypoints = waypoints.slice(0, -1);
	}
}

/** Shows the days of the current waypoints. */
function planTrip() {
	settings.elements.mode.value = "MULTI_DAY";
	choosingTrip = false;
	selectedDay = null;
	return modeChanged();
}

/** Whether there is no round trip yet, so that whole ones can be suggested. */
const canSuggest = () => mode() === "ROUND_TRIP" && waypoints.length < 2;

/** The opening for which a start is being looked for, and the one for which the browser looks for the location. */
let findingStart = null;
let locating = null;
/** The start that was set without being asked for. */
let presetStart = null;

/** Planning begins at the location if the browser does not have to ask for it, otherwise at home. */
async function findStart() {
	const opening = openings;
	if (findingStart === opening) {
		return;
	}
	const isMissing = () => waypoints.length === 0 && isPlanning() && !saving && opening === openings;
	findingStart = opening;
	let place = null;
	if (isMissing() && await myLocation.isAllowed() && isMissing()) {
		locating = opening;
		showHint();
		const position = await myLocation.findStart();
		place = position && { lon: position.lng, lat: position.lat, label: null };
		if (locating === opening) {
			locating = null;
			showHint();
		}
	}
	place ??= await findHome();
	if (findingStart === opening) {
		findingStart = null;
	}
	// the user may have been faster, or is about to choose another one
	const isChoosing = [...panel.querySelectorAll(".stop__search")].some((field) => field.value || field === document.activeElement);
	if (place && isMissing() && !isChoosing) {
		presetStart = foundWaypoint({ lon: place.lon, lat: place.lat, label: place.label ?? null });
		if (searching()) {
			waypoints = [presetStart];
			modeChanged();
		} else {
			addStart(presetStart);
		}
		if (!routeMap.isVisible([place.lon, place.lat])) {
			routeMap.focus([place.lon, place.lat]);
		}
	}
}

/** What depends on whether there already is a route. While a trip is looked for, that has its own supplies. */
function showBlocks() {
	suggestions.show(canSuggest() ? { start: waypoints[0] } : null);
	showOtherWays();
	$("#suggestions").hidden = searching() || planningTrip();
	supply.setVisible(!searching());
	// a calculated trip has its nights, a route that became one still needs them
	lodging.setVisible(!searching() && (!planningTrip() || limits === null || !hasNights() || waypoints.some(isWithoutLodging)));
}

/** `isReady` tells that the route belongs to the current waypoints. */
function showOtherWays(isReady = false) {
	const isRoute = !searching() && !canSuggest();
	otherWays.show(isRoute ? { waypoints, mode: mode(), profile: bikeProfile() } : null, route, isReady);
}

/** Either the form for a trip or the current route is visible. */
function modeChanged() {
	if (searching()) {
		poiSearch.endAreaSearch();
	} else {
		routeMode = mode();
	}
	const isPreset = waypoints.length === 1 && waypoints[0] === presetStart;
	trips.setActive(mode() === "MULTI_DAY" && choosingTrip, {
		start: isPreset ? null : waypoints[0], presetStart: isPreset ? presetStart : null,
		// a trip that returns to its start has another destination to look for
		destination: waypoints.length > 1 && !returnsToStart(routeMode) && !isSamePlace(waypoints[0], waypoints.at(-1)) ? waypoints.at(-1) : null,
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
	const nameOf = (input) => input.labels[0].textContent;
	const chosen = [settings.querySelector("[name=bike]:checked"), settings.querySelector(`[name=profile-${settings.elements.bike.value}]:checked`)];
	const [bikeName, ways] = chosen.map(nameOf);
	$("#bike-value").textContent = `${bikeName}, ${ways[0].toLowerCase()}${ways.slice(1)}`;
	speed.show(ownSpeed);
	suggestions.setBike(settings.elements.bike.value);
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

/** While a route is loaded or saved, changes would be lost. */
function setInert(inert) {
	panel.inert = inert;
	figures.inert = inert;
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
	pin.setAttribute("aria-label", `${titleOf(poi)}, ${stopName(index, stops, isTrip)}`);
	return pin;
}

/** The pin can be pressed with the pointer or the keyboard. */
function makePressable(pin, onPress) {
	pin.tabIndex = 0;
	pin.setAttribute("role", "button");
	pin.addEventListener("click", (event) => {
		// it must neither deselect what it has just selected nor add a waypoint
		event.stopPropagation();
		onPress();
	});
	pin.addEventListener("keydown", (event) => {
		if (event.key === "Enter" || event.key === " ") {
			event.preventDefault();
			onPress();
		}
	});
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
			makePressable(pin, () => poiSearch.toggleInfo(poi));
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
		return myLocation.isHere(waypoints[0]) ? "Mein Standort" : "Start";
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

/** Emphasizes the waypoint and moves the map there. Again ends that, unless the map has been moved away from it. */
function mark(index) {
	const waypoint = waypoints[index];
	const position = [waypoint.lon, waypoint.lat];
	marked = marked === waypoint && routeMap.isVisible(position) ? null : waypoint;
	panel.querySelectorAll("[data-mark-waypoint]").forEach((name) => {
		name.setAttribute("aria-pressed", waypoints[name.dataset.markWaypoint] === marked);
	});
	highlightMarkers(index);
	if (marked) {
		routeMap.focus(position);
	}
}

function unmark() {
	marked = null;
	panel.querySelectorAll("[data-mark-waypoint]").forEach((name) => name.setAttribute("aria-pressed", false));
	highlightMarkers();
}

function moveWaypoint(from, to) {
	waypoints.splice(to, 0, ...waypoints.splice(from, 1));
	waypointsChanged();
}

function removeWaypoint(index) {
	waypoints.splice(index, 1);
	waypointsChanged();
}

/** Opens the popup of a waypoint, where it can be removed, or closes that. */
function toggleWaypoint(index) {
	const night = planningTrip() && isNight(waypoints, index);
	const meters = index > 0 ? route?.waypointDistances?.[index] : undefined;
	poiSearch.toggleWaypoint(waypoints[index], {
		poi: waypointPois.get(waypoints[index].poiId),
		name: waypointName(index),
		details: [
			meters !== undefined && `Nach ${formatKilometers(meters)}`,
			night && "Ohne diese Übernachtung werden die beiden Tage einer.",
		].filter(Boolean),
		// a trip keeps its start and destination, as in the panel
		onRemove: planningTrip() && (index === 0 || index === waypoints.length - 1) ? null : () => canChangePois() && removeWaypoint(index),
	});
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
	if (waypoints.length > 0) {
		// they have another one, for example that of a suggestion
		destination = null;
	}
	poiSearch.closeWaypoint();
	markers.forEach((marker) => marker.remove());
	markers = [];
	if (searching()) {
		return;
	}
	markers = waypoints.map((waypoint, index) => {
		const pin = createWaypointPin(index);
		pin.title = waypointName(index);
		makePressable(pin, () => toggleWaypoint(index));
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
	if (waypoints.length === 0) {
		items.push(createMissingPlace("S", "Start", createPlaceField({ name: "Start", role: "start", locate: myLocation.locateStart, onChoose: chooseStart })));
	}
	if (waypoints.length < 2 && !returnsToStart(mode())) {
		items.push(destination ? createDestination()
			: createMissingPlace("1", "Ziel", createPlaceField({ name: "Ziel", role: "destination", onChoose: chooseDestination })));
	}
	if (returnsToStart(mode())) {
		const back = element("li", "stop stop--return");
		back.append(element("span", "stop__symbol", "S"), element("span", "stop__name", "Zurück am Start"),
			createArrival(), element("span", "stop__distance"));
		items.push(back);
	}
	waypointList.replaceChildren(...items);
	showDistances();
	$("#clear").hidden = waypoints.length === 0;
	showAddStop();

	showHint();
}

function showHint() {
	hint.hidden = waypoints.length > 1;
	if (locating !== null && locating === openings) {
		hint.textContent = "Dein Standort wird gesucht …";
	} else {
		hint.textContent = suggestions.hint() ?? (waypoints.length === 0
			? "Suche den Start oder klicke auf die Karte."
			: "Suche den nächsten Wegpunkt oder klicke auf die Karte.");
	}
}

/** Whether the waypoints can be changed. The user may have done something else while the browser was looking for the location. */
const canPlan = () => !searching() && !saving && views.plannerVisible();

const foundWaypoint = ({ lon, lat, label }) => ({ lon, lat, label, poiId: null });

/** The start may have been set on the map in the meantime. */
function chooseStart(place) {
	if (waypoints.length === 0 && canPlan()) {
		addStart(foundWaypoint(place));
		showPlaces(routeMap, waypoints);
		// only there without a destination
		waypointList.querySelector(".stop__search")?.focus();
	}
}

function addStart(waypoint) {
	waypoints = [waypoint, ...(destination && !returnsToStart(mode()) ? [destination] : [])];
	destination = null;
	waypointsChanged();
}

function chooseDestination(place) {
	if (!canPlan()) {
		return;
	}
	if (waypoints.length === 0) {
		destination = foundWaypoint(place);
		renderWaypoints();
		showPlaces(routeMap, [destination]);
		waypointList.querySelector(".stop__search")?.focus();
	} else {
		waypoints.push(foundWaypoint(place));
		waypointsChanged();
		showPlaces(routeMap, waypoints);
		addStopButton.focus();
	}
}

/** The row and the pin of a destination without a start. */
function createDestination() {
	const change = (place) => {
		destination = place && foundWaypoint(place);
		renderWaypoints();
		if (destination) {
			showPlaces(routeMap, [destination]);
		}
	};
	const position = [destination.lon, destination.lat];
	// the address of home may be unknown
	const title = destination.label ?? "Ziel";
	const pin = element("div", "marker", "1");
	pin.title = title;
	markers.push(routeMap.addMarker(pin, position));
	return createPlace("1", "Ziel", {
		title, createField: createPlaceField, edit: { role: "destination", onChoose: change },
		onShow: () => routeMap.focus(position),
		onHover: (hovered) => pin.classList.toggle("marker--highlighted", hovered),
		onRemove: () => change(null),
	});
}

/** Another place takes that of the waypoint, a trip still stays there. */
function replaceWaypoint(waypoint, place) {
	const index = waypoints.indexOf(waypoint);
	if (index !== -1 && canPlan()) {
		const replaced = { ...foundWaypoint(place), ...(waypoint.nights && { nights: waypoint.nights }) };
		waypoints[index] = replaced;
		marked = null;
		waypointsChanged();
		showPlaces(routeMap, waypoints);
	}
}

/** A round trip can grow as soon as it has a start, otherwise the next place is the destination. */
function showAddStop() {
	stopSearchList.replaceChildren();
	addStopButton.hidden = waypoints.length < (returnsToStart(mode()) ? 1 : 2);
}

function searchStop() {
	const close = () => {
		showAddStop();
		addStopButton.focus();
	};
	const field = createPlaceField({
		name: "Zwischenziel", onCancel: close, onLeave: showAddStop,
		onChoose(place) {
			if (canPlan()) {
				const waypoint = foundWaypoint(place);
				waypoints.splice(cheapestIndex(stops(), editableRoute(), [place.lon, place.lat]), 0, waypoint);
				waypointsChanged();
				showPlaces(routeMap, waypoints);
			}
			close();
		},
	});
	const row = createMissingPlace("", "Zwischenziel", field);
	row.querySelector(".stop__symbol").classList.add("stop__symbol--via");
	stopSearchList.replaceChildren(row);
	addStopButton.hidden = true;
	field.focus();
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
	label.addEventListener("click", () => {
		if (day) {
			mark(index);
			return;
		}
		const waypoint = waypoints[index];
		if (marked !== waypoint || !routeMap.isVisible([waypoint.lon, waypoint.lat])) {
			mark(index);
		}
		editName(label, createPlaceField, {
			name, value: name, locate: index === 0 ? myLocation.locateStart : null,
			role: index === 0 ? "start" : index === waypoints.length - 1 && !returnsToStart(mode()) ? "destination" : null,
			onChoose: (place) => replaceWaypoint(waypoint, place),
			onClose: unmark,
		});
	});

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
	item.append(handle, symbol, label, createArrival(),
		element("span", "stop__distance"), remove);
	return item;
}

/** The items stay in place, because one of them may be dragged or focused when the route arrives. */
function showDistances() {
	waypointList.querySelectorAll(".stop__distance").forEach((distance, index) => {
		const meters = route?.waypointDistances?.[index];
		distance.textContent = meters === undefined ? "" : formatKilometers(meters);
	});
	showWaypointArrivals();
}

/** What is planned or looked at, as far as it matters when and where somebody rides. Null if there is nothing. */
function describeRide() {
	if (!route || previewingImport) {
		return null;
	}
	if (shownTour) {
		return describeTour();
	}
	if (!isPlanning() || searching() || !route.waypointDistances || !(speed.value() >= 5 && speed.value() <= 60)) {
		return null;
	}
	const days = shownDays();
	return {
		route, speed: speed.value(), days: days.map(({ number, from, to }) => ({ number, from, to })),
		selectedDay: days[selectedDay ?? -1]?.number ?? null, places: pois,
		stops: route.waypointDistances.map((meters, index) => ({
			meters, place: waypointPois.get(waypoints[index]?.poiId) ?? null, symbol: waypoints[index] ? waypointSymbol(index) : "",
		})),
	};
}

/** The same for a saved tour. It does not tell where its waypoints are, only where its days end. */
function describeTour() {
	const { waypoints: saved = [], waypointPois: places, pois: remembered = [], mode: savedMode } = shownTour;
	const isTrip = savedMode === "MULTI_DAY";
	const days = detail.days();
	const nights = saved.map((_, index) => index).filter((index) => isNight(saved, index));
	const known = poisById(places);
	const total = route.distances.at(-1);
	const distanceOf = ({ lon, lat }, index) => {
		if (index === 0) {
			return 0;
		}
		if (index === saved.length - 1 && !returnsToStart(savedMode)) {
			return total;
		}
		return days[nights.indexOf(index)]?.to ?? project([lon, lat], route).distanceFromStart;
	};
	return {
		route, speed: Number($("#tour-ride").dataset.speed), days, selectedDay: detail.selectedDay(), places: remembered,
		stops: saved.map((stop, index) => ({
			meters: Math.min(distanceOf(stop, index), total), place: known.get(stop.poiId) ?? null, symbol: waypointSymbol(index, saved, isTrip),
		})),
	};
}

/** Not while a route is calculated, because then the waypoints do not belong to the visible one. It tells when it has arrived. */
function rideChanged() {
	if (!("loading" in panel.dataset)) {
		ride.changed();
	}
}

/** When the rider is at each waypoint, and on which day. Until the answer for a new route has arrived there are none. */
function showArrivals() {
	if (isPlanning()) {
		showWaypointArrivals();
		renderDays();
	} else if (shownTour) {
		detail.showTimes(ride.adviceFor(route)?.days ?? []);
	}
}

function showArrival(item, index) {
	const advice = ride.adviceFor(route);
	const arrival = advice?.arrivals[index];
	const time = item.querySelector(".stop__arrival");
	if (!arrival) {
		time.textContent = "";
		time.removeAttribute("title");
		return;
	}
	// the day of a trip already tells its date
	const start = planningTrip() ? advice.days.find(({ number }) => number === arrival.day).start : advice.departure;
	time.textContent = formatArrival(arrival.time, start);
	time.title = `${index === 0 ? "Abfahrt" : "Ankunft"}: ${formatDate(arrival.time)}, ${formatClock(arrival.time)} Uhr`;
}

function showWaypointArrivals() {
	waypointList.querySelectorAll(".stop:has(.stop__arrival)").forEach(showArrival);
}

/** The waypoints between the start and the end of the selected day. */
function createDayStops({ first, last }) {
	const list = element("ol", "stops");
	for (let index = first + 1; index < last; index++) {
		const item = createStop(index);
		const meters = route?.waypointDistances?.[index] - route?.waypointDistances?.[first];
		item.querySelector(".stop__distance").textContent = Number.isNaN(meters) ? "" : formatKilometers(meters);
		showArrival(item, index);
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
	$("#trip-days-hint").hidden = hasNights();
	tripDays.render({
		days: daysOf(waypoints, route), waypoints, selected: selectedDay, limits, speed: speed.value(), marked,
		times: ride.adviceFor(route)?.days ?? [],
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
	ride.dayChanged();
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
	const poi = tripLodgings.target(waypoints[day.last], meters);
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
	const moves = direction && day ? tripLodgings.movesOf(waypoints[day.last]) : undefined;
	const poi = direction ? (direction > 0 ? moves?.later : moves?.earlier) : nightTarget;
	nightTarget = null;
	showPosition(null);
	if (day && poi) {
		moveNight(day.last, poi);
	}
}

/** Names the days on the map. Other ways have the same colors, so there are no names while they are compared. */
function showDayLabels() {
	dayLabels.show((otherWays.isComparing() ? [] : shownDays()).map((day) => ({
		coordinates: part(route, day.from, day.to), color: day.color, textColor: day.textColor, strong: day.index === selectedDay,
		text: `Tag ${day.number}: ${Math.round((day.to - day.from) / 1000)} km`,
		onClick: () => selectDay(day.index === selectedDay ? null : day.index),
	})));
}

/** Shows the days on the map and in the elevation profile. */
function showNights() {
	const days = shownDays();
	showDayLabels();
	profile.setDays(days.map(({ index, from, to, number, color }) => ({
		from, to, name: `Tag ${number}`, color, faded: selectedDay !== null && index !== selectedDay,
	})));
}

/** Shows the route in the color of its slopes, or that of its days. */
function drawSlopes() {
	const days = shownDays();
	// with the weather around it the route has a single color
	if (ride.isWeather() && !section && !otherWays.isComparing()) {
		routeMap.setRouteParts(days.length > 0 ? plainParts(route, days, selectedDay) : [{ coordinates: route?.coordinates ?? [], slope: 0 }]);
		return;
	}
	if (days.length > 0 && section) {
		$("#slopes").hidden = true;
		routeMap.setRouteParts(sectionPartsOf(days));
		return;
	}
	if (days.length > 0) {
		$("#slopes").hidden = selectedDay === null || (route.slopes ?? []).length === 0;
		routeMap.setRouteParts(dayParts(route, days, selectedDay, routeMap.metersPerPixel()));
		return;
	}
	if (section || otherWays.isComparing()) {
		routeMap.setRouteParts(sectionParts());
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

const FIRST_SURFACES_MILLIS = 1000;
const MAX_SURFACES_MILLIS = 30_000;
let surfacesTimer = null;

/** Shows a line on the map with its elevation. How difficult the trails are only matters for a mountain bike. */
function drawRoute(newRoute, mountainBike = false) {
	route = newRoute && {
		...newRoute, distances: cumulativeDistances(newRoute.coordinates), trails: mountainBike ? trailsOf(newRoute) : [],
	};
	routeMap.setRoute(route?.coordinates ?? []);
	showProfile();
}

/** The figures belong to the planned route, not to a suggestion or a saved tour. Those of the last one stay while the box fades out. */
function showFigures() {
	if (route || suggested) {
		const hidden = Boolean(suggested) || !isPlanning();
		$("#route-numbers").hidden = hidden;
		$("#route-ways").hidden = hidden;
		// of a saved tour only the weather can be chosen there
		figures.hidden = hidden && (!shownTour || document.body.dataset.weather !== "true");
	}
	ride.setSuspended(Boolean(suggested) || !route);
}

function showProfile() {
	const shown = suggested ?? route;
	// it belongs to what has been visible
	if (section) {
		section = null;
		otherWays.setSection(null);
		showClickModes();
	}
	showSectionEnds();
	showFigures();
	$("#profile").style.setProperty("--section-color", suggested?.color ?? "");
	profile.update(shown?.coordinates ?? [], shown?.distances ?? [], knownSurfaces(shown), shown?.trails ?? [],
		// in the same colors as on the map
		!suggested && (previewingImport || isPlanning()) ? route?.slopes : []);
	profile.setStops((suggested ? suppliesOf(suggested) : []).map((poi) => ({
		id: poi.id, icon: iconOf(poi), label: poi.isAlternative ? `Alternative: ${titleOf(poi)}` : titleOf(poi),
		distanceFromStart: poi.distanceFromStart, isAlternative: poi.isAlternative,
	})));
}

const poisById = (list = []) => new Map(list.map((poi) => [poi.id, poi]));

const STOP_ID = "waypoint/";
/** The index of the waypoint with this id in the elevation profile, or -1 if it is another place. */
const stopIndex = (id) => (id?.startsWith(STOP_ID) ? Number(id.slice(STOP_ID.length)) : -1);

/** Shows the waypoints in the elevation profile. Of those with nothing but a name the type is not known. */
function showStops(stops, places, distanceOf, isTrip) {
	stopPlaces = {};
	stops.forEach((stop, index) => {
		const poi = places.get(stop.poiId);
		const night = isTrip && isNight(stops, index);
		// those of a trip have no number, and of a saved tour only the ones with a name are on the map
		if (poi || stop.label || night || (isPlanning() && !isTrip)) {
			stopPlaces[index] = {
				id: `${STOP_ID}${index}`, icon: poi ? iconOf(poi) : waypointSymbol(index, stops, isTrip), isNumber: !poi && !night,
				isEnd: index === 0 || index === stops.length - 1, night, movable: night && views.plannerVisible(),
				label: [poi ? titleOf(poi) : stop.label, stopName(index, stops, isTrip)].filter(Boolean).join(", "),
				// the server may round the length differently
				distanceFromStart: Math.min(distanceOf(stop, index), route.distances.at(-1)),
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
	poiSearch.setReadOnly(file?.pois ?? [], route, $("#import-places-list"));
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

/** Points out where the planned route or the selected round trip has this surface, or nothing with null. */
function highlightSurface(surface) {
	profile.highlightSurface(surface);
	routeMap.setSections(sectionsWith(suggested ?? route, surface));
}

/** Points out the trails of the planned route or the selected round trip with this difficulty, or nothing with null. */
function highlightTrail(trail) {
	profile.highlightTrail(trail);
	routeMap.setSections(trailsWith(suggested ?? route, trail));
}

/** Where the trip stays overnight, as far as it matters for other lodgings. */
const nightsOf = ({ waypointDistances }) => waypoints.flatMap((waypoint, index) => {
	const { lon, lat, poiId } = waypoint;
	return isNight(waypoints, index) ? [{
		distanceFromStart: waypointDistances[index], lon, lat,
		poiId: waypointPois.has(poiId) ? poiId : null, name: waypointPois.get(poiId)?.name ?? null,
	}] : [];
});

/** Shows the route that is being planned. */
function showRoute(newRoute) {
	drawRoute(newRoute, settings.elements.bike.value === "MTB");
	showOtherWays(Boolean(route?.waypointDistances));
	drawSlopes();
	lodging.setLength(route?.distances.at(-1) ?? 0);
	poiSearch.setRoute(route);
	tripLodgings.setRoute(...(planningTrip() && route?.waypointDistances ? [route, nightsOf(route)] : [null, []]));
	planActions.hidden = !route;
	ride.changed();
	if (!route) {
		highlightSurface(null);
		highlightTrail(null);
		showNights();
		return;
	}
	showSurfaces($("#surfaces"), route, highlightSurface);
	showTrails($("#trails"), route, highlightTrail);
	markClimbs();
	// a saved route does not tell where its waypoints are until it is calculated again
	if (route.waypointDistances) {
		showStops(waypoints, waypointPois, (_, index) => route.waypointDistances[index], planningTrip());
	}
	$("#distance").textContent = formatKilometers(route.distanceMeters);
	$("#ascent").textContent = formatAscent(route.ascentMeters);
	$("#climb-row").hidden = !route.steepest;
	$("#climb").textContent = route.steepest ? formatGradient(route.steepest.gradient) : "";
	$("#climb-row").title = `Stärkste Steigung: ${describeClimb(route.steepest)}`;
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
	// the route is not visible while looking for a trip, so there is nothing to undo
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

/** From each waypoint to the next one, with a key that tells whether it is the same leg. */
function legsOf({ waypoints: places, mode: routeMode, profile }) {
	const ends = returnsToStart(routeMode) ? [...places, places[0]] : places;
	return ends.slice(1).map((to, index) => {
		const from = ends[index];
		return { from, to, key: [profile, from.lon, from.lat, to.lon, to.lat].join() };
	});
}

const rememberLegs = (state) => legsOf(state).forEach(({ key }) => knownLegs.add(key));

/** Shows on the map which legs of the route are calculated, if that takes long enough to notice. Returns a function that ends it. */
function animateCalculation() {
	const timer = setTimeout(() => {
		// the map already shows the saved route, or the line that the new one follows
		if (hasUnsavedChanges()) {
			calculationAnimation.startLegs(legsOf(steps.current().state).filter(({ key }) => !knownLegs.has(key)));
		}
	}, SLOW_CALCULATION);
	return () => {
		clearTimeout(timer);
		calculationAnimation.stop();
	};
}

/** Shows the route of the current step, which is only calculated if that has not been done before. */
async function updateRoute() {
	calculation?.abort();
	retry = null;
	held = null;
	if (selectedDay !== null && (!planningTrip() || selectedDay >= daysOf(waypoints).length)) {
		selectedDay = null;
	}
	// what is visible stays until the route arrives
	preview.finish();
	const current = new AbortController();
	calculation = current;
	routeHandle.hide();
	insertionPreview.hide();
	showClickModes();
	showBlocks();
	showError("");
	panel.dataset.loading = "";
	showPois();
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
	const endAnimation = animateCalculation();
	try {
		const result = await calculateRoute(
			{ waypoints, mode: mode(), profile: bikeProfile() },
			current.signal,
		);
		if (current.signal.aborted) {
			return;
		}
		step.route = result;
		rememberLegs(step.state);
		showRoute(result);
	} catch (error) {
		if (error.name === "AbortError") {
			return;
		}
		showRoute(null);
		showError(panelMessage(error));
		if (error.isTold) {
			retry = updateRoute;
		}
	} finally {
		endAnimation();
	}
	delete panel.dataset.loading;
	showDetours();
	replacePreview();
	showDistances();
}

const unnamedWaypoint = ({ lng, lat }) => ({ lon: lng, lat, label: null, poiId: null });

const clickMode = (value) => clickModes.querySelector(`[value="${value}"]`);

/** Whether a click on the map extends the route instead of inserting a waypoint into it. A trip already has a destination. */
const extending = () => !planningTrip() && clickMode("extend").checked;

/** The choice only makes a difference once there is something to insert a waypoint into. The dice of a section needs its place. */
function showClickModes() {
	if (waypoints.length < 2) {
		clickMode("extend").checked = true;
	}
	clickModes.hidden = searching() || planningTrip() || waypoints.length < 2 || section !== null;
}

/** Where a click on the map adds a waypoint. */
const clickedIndex = ({ lng, lat }) => (extending() ? waypoints.length : cheapestIndex(stops(), editableRoute(), [lng, lat]));

function addWaypoint(position) {
	if (waypoints.length === 0) {
		addStart(unnamedWaypoint(position));
		return;
	}
	waypoints.splice(clickedIndex(position), 0, unnamedWaypoint(position));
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

/** While the route is saved or loaded a change would be lost. */
const canChangePois = () => views.plannerVisible() && !saving && !panel.inert;

/** Where the place belongs between the waypoints. */
function poiIndex({ lon, lat }) {
	const current = editableRoute();
	return current
		? insertionIndex(stops(), current, project([lon, lat], current).distanceFromStart)
		: cheapestIndex(stops(), null, [lon, lat]);
}

/** A lodging this close to a night without one along the route is for that night, in meters. */
const SAME_NIGHT = 10_000;

/** The index of the night that the lodging is for, or -1 if it is a further one. */
function nightWithoutLodging(poi) {
	const current = editableRoute();
	if (!current) {
		return -1;
	}
	const { distanceFromStart } = project([poi.lon, poi.lat], current);
	const away = (index) => Math.abs(current.waypointDistances[index] - distanceFromStart);
	return waypoints.map((_, index) => index).filter((index) => isWithoutLodging(waypoints[index], index) && away(index) <= SAME_NIGHT)
		.sort((a, b) => away(a) - away(b))[0] ?? -1;
}

/** The place becomes a waypoint, so it does not have to be remembered any longer. */
function insertPoi(poi) {
	if (!canChangePois()) {
		return;
	}
	const night = planningTrip() && isLodging(poi) ? nightWithoutLodging(poi) : -1;
	const nights = waypoints[night]?.nights ?? 1;
	if (night !== -1) {
		waypoints.splice(night, 1);
	}
	waypoints.splice(night === -1 ? poiIndex(poi) : night, 0,
		{ lon: poi.lon, lat: poi.lat, label: null, poiId: poi.id, ...(planningTrip() && isLodging(poi) && { nights }) });
	waypointPois.set(poi.id, storedPoi(poi));
	pois = pois.filter(({ id }) => id !== poi.id);
	waypointsChanged();
}

/** Without what depends on the route. */
const storedPoi = ({ id, type, name, openingHours, website, bikeFriendly, tents, lon, lat }) =>
	({ id, type, name, openingHours, website, bikeFriendly, tents, lon, lat });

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
		rideChanged();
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
		// a planned route stays as it is, without nights it is a trip of one day
		choosingTrip = waypoints.length < 2;
		keepWayBack(routeMode, mode());
		if (planningTrip()) {
			stayAtLodgings();
		}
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

clickModes.addEventListener("change", () => insertionPreview.refresh());
// otherwise the next key, for example Escape, would show the focus on it. A click with the keyboard has no detail.
clickModes.addEventListener("click", ({ target, detail }) => detail > 0 && target.blur());
// the dashed line shows at once what a click does now
document.addEventListener("keydown", (event) => {
	if (event.key !== "Escape" || event.defaultPrevented || clickModes.hidden || saving || routeMap.isMarkerHeld()
		|| event.target.matches("input:not([type=radio])") || document.querySelector("dialog[open], :popover-open, .is-sorting")) {
		return;
	}
	event.preventDefault();
	const chosen = clickMode(extending() ? "insert" : "extend");
	chosen.checked = true;
	if (clickModes.contains(document.activeElement)) {
		chosen.focus();
	}
	insertionPreview.refresh();
});

makeSortable(waypointList, ".stop--sortable", moveWaypoint);
addStopButton.addEventListener("click", searchStop);
$("#trip-other").addEventListener("click", () => {
	choosingTrip = true;
	modeChanged();
});
$("#clear").addEventListener("click", () => {
	waypoints = [];
	destination = null;
	waypointsChanged();
});

async function storeTour(name) {
	const tour = editedTour(name);
	const edited = tourId;
	const saved = openings;
	// changes made from now on would be lost
	setInert(true);
	try {
		const { id } = edited ? await updateTour(edited, tour) : await createTour(tour);
		return saved === openings ? String(id) : null;
	} finally {
		if (saved === openings) {
			setInert(false);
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

/**
 * Opens a saved tour, or starts a new route if there is no id. It may follow a `source`, the path of an imported tour or
 * a ride. Otherwise the settings stay for a new route.
 */
async function open(id, source = null) {
	const opening = ++openings;
	calculation?.abort();
	retry = null;
	poiSearch.endAreaSearch();
	held = null;
	preview.remove();
	suggestions.clear();
	trips.clear();
	tripLodgings.setOptions(null);
	lodging.reset();
	tourId = null;
	shownTour = null;
	ride.reset();
	ride.place();
	$("#save-shared").hidden = true;
	waypoints = [];
	destination = null;
	pois = [];
	alternatives = new Set();
	marked = null;
	limits = null;
	ownSpeed = null;
	selectedDay = null;
	original = [];
	following = Boolean(source);
	showOriginal();
	steps.start(routeState());
	let tour = null;
	let problem = null;
	if (id || source) {
		setInert(true);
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
			problem = error;
		}
		if (opening !== openings) {
			return;
		}
	}
	setInert(false);
	tourId = tour ? id : null;
	if (tourId) {
		// only a hint, the tour can be changed without it
		isTourShared(tourId).then((shared) => {
			if (opening === openings) {
				$("#save-shared").hidden = !shared;
			}
		}).catch(() => {});
	}
	const lineVisible = original.length > 0;
	original = tour?.original ?? [];
	following &&= Boolean(tour);
	waypoints = tour?.waypoints ?? [];
	pois = tour?.pois ?? [];
	waypointPois = poisById(tour?.waypointPois);
	tourName = tour?.name ?? "";
	$("#cancel").href = source ?? (tour ? `/touren/${id}` : "/touren");
	limits = tour?.limits ?? null;
	ownSpeed = tour?.speed ?? null;
	choosingTrip = !tour;
	if (tour) {
		settings.elements.mode.value = tour.mode;
		selectBikeProfile(tour.profile);
		// it is already complete
		clickMode("insert").checked = true;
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
		rememberLegs(routeState());
		showDistances();
		routeMap.fit(tour.coordinates);
	}
	showError(problem ? panelMessage(problem) : "");
	if (problem?.isTold) {
		retry = () => open(id, source);
	}
	if (!id && !source) {
		findStart();
	}
}

// also when the page is loaded again, unless it is kept to come back to it
window.addEventListener("pagehide", (event) => !event.persisted && calculation?.abort());

/** Removes everything that belongs to planning from the map. Whatever has not been saved is discarded. */
function close() {
	openings++;
	poiSearch.endAreaSearch();
	setInert(false);
	tourId = null;
	original = [];
	following = false;
	showOriginal();
	waypoints = [];
	destination = null;
	pois = [];
	marked = null;
	limits = null;
	ownSpeed = null;
	selectedDay = null;
	steps.start(routeState());
	suggestions.clear();
	suggestions.show(null);
	otherWays.show(null, null);
	trips.clear();
	trips.setActive(false);
	waypointsChanged();
}

watchReachability((problem) => {
	if (!problem) {
		retry?.();
	}
});
watchConnection();

/** Less than two waypoints are not a route yet, so there is nothing to lose. */
function hasUnsavedChanges() {
	return waypoints.length > 1 && editorState() !== savedState;
}

/** Asks until the surfaces of an imported tour or a ride have been found, less often the longer it takes. */
async function awaitSurfaces(tour, path, delay = FIRST_SURFACES_MILLIS) {
	const shown = route;
	let surfaces = null;
	try {
		({ surfaces } = await loadSurfaces(path));
	} catch {
		// they are not worth an error message, the next visit asks again
		return;
	}
	if (route !== shown) {
		return;
	}
	if (surfaces === null) {
		surfacesTimer = setTimeout(() => awaitSurfaces(tour, path, Math.min(1.5 * delay, MAX_SURFACES_MILLIS)), delay);
		return;
	}
	// a ride is not loaded again
	tour.surfaces = surfaces;
	route.surfaces = surfaces;
	route.trails = $("#tour-trails") ? trailsOf(route) : [];
	profile.setSurfaces(knownSurfaces(route), route.trails);
	detail.surfacesFound();
}

const pictures = createPictures(routeMap, $("#tours"));
const views = setupViews({
	routeMap,
	planner: { open, close, save, hasUnsavedChanges, name: () => tourName },
	showTour(tour, animate, path) {
		clearTimeout(surfacesTimer);
		detail.show(null);
		// rides are over, so there is no place for it
		const place = $("#tour-ride");
		shownTour = tour && place ? tour : null;
		ride.reset();
		ride.place(shownTour && place);
		// only there for mountain bikes
		drawRoute(tour, Boolean($("#tour-trails")));
		detail.show(route);
		pictures.show(Boolean(tour));
		showTourPois(tour);
		showTourStops(tour);
		showStops(tour?.waypoints ?? [], poisById(tour?.waypointPois), ({ lon, lat }) => project([lon, lat], route).distanceFromStart,
			tour?.mode === "MULTI_DAY");
		if (!isPlanning()) {
			ride.changed();
		}
		if (tour) {
			routeMap.fit(tour.coordinates, { animate });
			if (tour.surfaces === null) {
				awaitSurfaces(tour, path);
			}
		}
	},
	showImport,
	deselectPlace: detail.deselect,
	openHome: () => home?.open(),
	recordingsChanged() {
		reloadHeatmap();
		reloadFrequentPlaces();
	},
});
setupGarminSync(document.querySelector("#tours"));

// how long the colors blend depends on the zoom
routeMap.map.on("zoomend", () => {
	if (previewingImport || (views.plannerVisible() && !held)) {
		drawSlopes();
	}
});

/** What can be searched on the visible part of the map. While results of the dice are compared they are in the way. */
function openMapMenu(lngLat) {
	if (canChangePois() && !searching() && !suggestions.isHolding() && !otherWays.isHolding()) {
		poiSearch.openAreaMenu(lngLat);
	}
}

// the handle on the route tells about a click itself
routeMap.map.on("contextmenu", ({ lngLat }) => openMapMenu(lngLat.wrap()));

routeMap.map.on("click", (event) => {
	const supply = views.plannerVisible() ? suggestions.selectSupply(event.point) : null;
	if (supply) {
		toggleSupply(supply);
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
	} else if (suggestions.isHolding()) {
		suggestions.clickMap(event);
	} else if (otherWays.isHolding()) {
		otherWays.clickMap(event);
	} else {
		addWaypoint(event.lngLat.wrap());
	}
});
