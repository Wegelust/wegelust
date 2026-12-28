import { calculateRoute, createTour, loadTour, updateTour } from "./api.js";
import { createElevationProfile } from "./elevation-profile.js";
import { formatAscent, formatKilometers } from "./format.js";
import { setupHeatmap } from "./heatmap.js";
import { cumulativeDistances } from "./line.js";
import { createPoiSearch } from "./pois.js";
import { createMap } from "./route-map.js";
import { createSuggestions } from "./suggestions.js";

const $ = (selector) => document.querySelector(selector);
const settings = $("#settings");
const saveForm = $("#save");
const saveStatus = $("#save-status");
const exportLink = $("#export");
const errorMessage = $("#error");
const figures = $("#figures");
const hint = $("#hint");

let tourId = document.body.dataset.tourId ?? null;
const existing = tourId ? await loadTour(tourId).catch((error) => {
	showError(error.message);
	return null;
}) : null;
const imported = existing?.mode === "IMPORTED";

let waypoints = existing?.waypoints ?? [];
let route = null;
let markers = [];
let calculation = null;

const routeMap = createMap("map", document.body.dataset);
const position = document.createElement("div");
position.className = "marker marker--position";
let positionMarker = null;

const profile = createElevationProfile($("#profile"), (index) => {
	positionMarker?.remove();
	positionMarker = index === null ? null : routeMap.addMarker(position, route.coordinates[index].slice(0, 2));
});
const poiSearch = createPoiSearch(routeMap, imported ? null : insertPoi);
setupHeatmap(routeMap);

const mode = () => settings.elements.mode.value;
/** Each kind of bike has its own choice of profiles. */
const profileChoice = () => settings.elements[`profile-${settings.elements.bike.value}`];
const bikeProfile = () => profileChoice().value;

const suggesting = () => mode() === "SUGGESTIONS";
const suggestions = createSuggestions(routeMap, bikeProfile, (suggestion) => {
	settings.elements.mode.value = "ROUND_TRIP";
	waypoints = suggestion.waypoints;
	modeChanged().then(() => route && routeMap.fit(route.coordinates));
});

/** Either the suggestions or the current route are visible. */
function modeChanged() {
	suggestions.setActive(suggesting(), waypoints[0]);
	$("#signpost").hidden = suggesting();
	return waypointsChanged();
}

function showProfileChoice() {
	settings.querySelectorAll("[data-bike]").forEach((choice) => {
		choice.hidden = choice.dataset.bike !== settings.elements.bike.value;
	});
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

function showSaveStatus(message, isError = false) {
	saveStatus.textContent = message;
	saveStatus.classList.toggle("message--error", isError);
	saveStatus.hidden = !message;
}

function waypointName(index) {
	if (waypoints[index].label) {
		return waypoints[index].label;
	}
	if (index === 0) {
		return "Start";
	}
	return index === waypoints.length - 1 && mode() === "A_TO_B" ? "Ziel" : `Wegpunkt ${index}`;
}

function renderWaypoints() {
	markers.forEach((marker) => marker.remove());
	markers = [];
	if (suggesting()) {
		return;
	}
	markers = waypoints.map((waypoint, index) => {
		const pin = document.createElement("div");
		pin.className = "marker";
		pin.textContent = index === 0 ? "S" : index;
		pin.title = waypointName(index);
		pin.addEventListener("click", (event) => event.stopPropagation());
		const marker = routeMap.addMarker(pin, [waypoint.lon, waypoint.lat], { draggable: true });
		marker.on("dragend", () => {
			const { lng, lat } = marker.getLngLat().wrap();
			// a moved waypoint is no longer the named place
			waypoints[index] = { lon: lng, lat, label: null };
			waypointsChanged();
		});
		return marker;
	});

	const items = waypoints.map((_, index) => {
		const name = waypointName(index);
		const remove = document.createElement("button");
		remove.type = "button";
		remove.className = "signpost__remove";
		remove.textContent = "✕";
		remove.setAttribute("aria-label", `${name} entfernen`);
		remove.addEventListener("click", () => {
			waypoints.splice(index, 1);
			waypointsChanged();
		});
		return stop(name, route?.waypointDistances?.[index], remove);
	});
	if (mode() === "ROUND_TRIP" && waypoints.length > 1) {
		items.push(stop("Zurück am Start", route?.waypointDistances?.at(-1)));
	}
	$("#waypoints").replaceChildren(...items);
	$("#clear").hidden = waypoints.length === 0;

	hint.hidden = waypoints.length > 1;
	hint.textContent = waypoints.length === 0
		? "Klicke auf die Karte, um den Startpunkt zu setzen."
		: "Klicke auf die Karte, um den nächsten Wegpunkt zu setzen.";
}

function stop(name, distance, removeButton) {
	const item = document.createElement("li");
	item.className = "signpost__stop";
	const label = document.createElement("span");
	label.className = "signpost__stop-name";
	label.textContent = name;
	label.title = name;
	const kilometers = document.createElement("span");
	kilometers.className = "signpost__distance";
	kilometers.textContent = distance === undefined ? "" : formatKilometers(distance);
	item.append(label, kilometers, ...(removeButton ? [removeButton] : []));
	return item;
}

function showRoute(newRoute) {
	route = newRoute && { ...newRoute, distances: cumulativeDistances(newRoute.coordinates) };
	routeMap.setRoute(route?.coordinates ?? []);
	profile.update(route?.coordinates ?? [], route?.distances ?? []);
	poiSearch.setRoute(route);
	figures.textContent = route
		? `${formatKilometers(route.distanceMeters)}, ${formatAscent(route.ascentMeters)}`
		: "";
	saveForm.hidden = !route;
}

async function waypointsChanged() {
	calculation?.abort();
	const current = new AbortController();
	calculation = current;
	showError("");
	showSaveStatus("");
	exportLink.hidden = true;
	if (waypoints.length < 2 || suggesting()) {
		delete figures.dataset.loading;
		showRoute(null);
		renderWaypoints();
		return;
	}
	renderWaypoints();
	figures.dataset.loading = "";
	try {
		const result = await calculateRoute(
			{ waypoints, mode: mode(), profile: bikeProfile() },
			current.signal,
		);
		if (current.signal.aborted) {
			return;
		}
		showRoute(result);
	} catch (error) {
		if (error.name === "AbortError") {
			return;
		}
		showRoute(null);
		showError(error.message);
	}
	delete figures.dataset.loading;
	renderWaypoints();
}

function addWaypoint({ lng, lat }) {
	waypoints.push({ lon: lng, lat, label: null });
	waypointsChanged();
}

/** Inserts the place between the two waypoints it lies between. */
function insertPoi(poi) {
	const next = route.waypointDistances.findIndex((distance) => distance > poi.distanceFromStart);
	const end = mode() === "A_TO_B" ? waypoints.length - 1 : waypoints.length;
	const index = next === -1 ? end : Math.max(next, 1);
	waypoints.splice(index, 0, { lon: poi.lon, lat: poi.lat, label: poi.name.slice(0, 200) });
	waypointsChanged();
}

function showExport() {
	exportLink.href = `/touren/${tourId}/gpx`;
	exportLink.hidden = false;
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

$("#add-center").addEventListener("click", () => addWaypoint(routeMap.map.getCenter().wrap()));
$("#clear").addEventListener("click", () => {
	waypoints = [];
	waypointsChanged();
});

saveForm.addEventListener("submit", async (event) => {
	event.preventDefault();
	const button = saveForm.querySelector("button");
	const name = saveForm.elements.name.value;
	const tour = { name, mode: mode(), profile: bikeProfile(), waypoints };
	button.disabled = true;
	try {
		if (tourId) {
			await updateTour(tourId, tour);
		} else {
			tourId = (await createTour(tour)).id;
			history.replaceState(null, "", `/touren/${tourId}`);
		}
		$("#signpost-title").textContent = name;
		showSaveStatus("Tour gespeichert.");
		showExport();
	} catch (error) {
		showSaveStatus(error.message, true);
	} finally {
		button.disabled = false;
	}
});

if (existing) {
	$("#signpost-title").textContent = existing.name;
	saveForm.elements.name.value = existing.name;
	showRoute(existing);
	routeMap.fit(existing.coordinates);
	showExport();
}

if (imported) {
	settings.hidden = true;
	$("#waypoint-actions").hidden = true;
	hint.textContent = "Importierte Strecke. Der Verlauf bleibt genau wie in der GPX-Datei.";
} else {
	if (existing) {
		settings.elements.mode.value = existing.mode;
		selectBikeProfile(existing.profile);
		// also provides the distances of the waypoints
		waypointsChanged().then(() => route && showExport());
	} else {
		// browsers may restore the previous choice when the page is reloaded
		showProfileChoice();
		modeChanged();
	}
	routeMap.map.on("click", (event) => {
		const position = event.lngLat.wrap();
		if (suggesting()) {
			suggestions.setStart(position);
		} else {
			addWaypoint(position);
		}
	});
}
