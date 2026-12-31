import { element } from "./dom.js";
import { createElevationProfile } from "./elevation-profile.js";
import { formatKilometers, formatMeters } from "./format.js";
import { cumulativeDistances, part, project } from "./line.js";
import { createPictures } from "./pictures.js";
import { createPoiSearch, iconOf, titleOf } from "./pois.js";
import { createRouteHover } from "./route-hover.js";
import { createMap } from "./route-map.js";
import { knownSurfaces, trailsOf } from "./surfaces.js";
import { setupTooltips } from "./tooltip.js";
import { createTourDetail } from "./tour-detail.js";

const PLACE_ZOOM = 14;
const NIGHT_ICON = "🌙";
/** So much of the line tells where a hidden part goes on, in pixels. Its last points alone may lead anywhere. */
const DIRECTION_LENGTH = 24;
/** Smaller and smaller dots that go on with a line which comes from below and ends in the middle. The area reacts to the pointer. */
const HIDDEN_DOTS = `<svg viewBox="-32 -32 64 64" aria-hidden="true">
	<circle cy="-11" r="2.9"/><circle cy="-20" r="2.3"/><circle cy="-28" r="1.7"/><path d="M-8-32H8V0H-8Z"/>
</svg>`;

const panel = document.querySelector("#tours");
const chart = document.querySelector("#profile");
let route = null;
/** The places the tour leads to, by their id in the elevation profile. */
const stops = new Map();

setupTooltips();

/** Pixels on each side of the map that are hidden behind the panel and the elevation profile. */
function coveredByControls() {
	const map = document.querySelector("#map").getBoundingClientRect();
	const { width, top, right } = panel.getBoundingClientRect();
	const chartTop = chart.hidden ? map.bottom : chart.offsetTop;
	// on small screens the panel is at the bottom and as wide as the map
	const below = width > map.width / 2;
	return {
		top: document.querySelector("#navigation").getBoundingClientRect().bottom - map.top,
		right: 0,
		bottom: map.bottom - (below ? Math.min(top, chartTop) : chartTop),
		left: below ? 0 : right - map.left,
	};
}

const routeMap = createMap("map", coveredByControls, document.body.dataset);
routeMap.setMapStyle(document.body.dataset.mapStyle);
const position = element("div", "marker marker--position");
let positionMarker = null;

function showPosition(lngLat) {
	positionMarker?.remove();
	positionMarker = lngLat && routeMap.addMarker(position, lngLat);
}

const profile = createElevationProfile(chart, {
	onHover: (index) => showPosition(index === null ? null : route.coordinates[index].slice(0, 2)),
	onHoverPoi(id) {
		stops.forEach(({ marker }, key) => marker.getElement().classList.toggle("marker--highlighted", key === id));
		places.hover(stops.has(id) ? null : id);
	},
	onSelectPoi(id) {
		const stop = stops.get(id);
		if (!stop) {
			places.toggle(id);
			return;
		}
		routeMap.focus([stop.lon, stop.lat], Math.max(routeMap.map.getZoom(), PLACE_ZOOM));
		if (stop.place) {
			places.toggleInfo(stop.place);
		}
	},
});
/** They can only be looked at. */
const places = createPoiSearch(routeMap, profile, { onEmphasize() {} });
const detail = createTourDetail(routeMap, profile, panel);
const pictures = createPictures(routeMap, panel);
createRouteHover(routeMap, () => route, (place) => {
	showPosition(place?.lngLat ?? null);
	profile.show(place?.distanceFromStart ?? null);
});

function showStops() {
	route.stops.forEach((stop, index) => {
		const { place, label, nights, lon, lat } = stop;
		const pin = element("div", `marker marker--poi marker--stop${nights > 0 ? " marker--night" : ""}`, place ? iconOf(place) : NIGHT_ICON);
		if (nights > 1) {
			pin.dataset.badge = `${nights}×`;
		}
		pin.title = [place ? titleOf(place) : label, nights > 0 && "Übernachtung"].filter(Boolean).join(", ");
		if (place) {
			pin.tabIndex = 0;
			pin.setAttribute("role", "button");
			pin.setAttribute("aria-label", pin.title);
			pin.addEventListener("click", (event) => {
				// otherwise the map would close it again
				event.stopPropagation();
				places.toggleInfo(place);
			});
			pin.addEventListener("keydown", (event) => {
				if (event.key === "Enter" || event.key === " ") {
					event.preventDefault();
					places.toggleInfo(place);
				}
			});
		}
		stops.set(`stop/${index}`, { ...stop, title: pin.title, icon: pin.textContent, marker: routeMap.addMarker(pin, [lon, lat]) });
	});
	profile.setStops([...stops].map(([id, { title, icon, nights, lon, lat }]) => ({
		id, icon, label: title, night: nights > 0, movable: false, isNumber: false, distanceFromStart: project([lon, lat], route).distanceFromStart,
	})));
}

function showPlaces() {
	places.setReadOnly(route.places, route, panel.querySelector("#tour-pois"), true);
	places.setDetours(new Map(route.places.map(({ id, lon, lat }) => {
		const meters = project([lon, lat], route).distance;
		return [id, `${meters < 1000 ? formatMeters(meters) : formatKilometers(meters)} entfernt`];
	})));
}

/** Marks where the line goes on without being visible, so that nobody takes that for the start or the destination. */
function showHiddenEnds() {
	const { coordinates, distances } = route;
	const length = distances.at(-1);
	// the days of a trip have their own colors
	const days = [...panel.querySelectorAll("[data-day]")];
	const ends = [
		{ hidden: route.startHidden, title: "Der Start ist verborgen", day: days[0], at: coordinates[0], before: (meters) => part(route, 0, meters).at(-1) },
		{ hidden: route.endHidden, title: "Das Ziel ist verborgen", day: days.at(-1), at: coordinates.at(-1), before: (meters) => part(route, length - meters, length)[0] },
	].filter(({ hidden }) => hidden).map(({ title, day, at, before }) => {
		const dots = element("div", "hidden-end");
		dots.innerHTML = HIDDEN_DOTS;
		dots.title = title;
		if (day) {
			dots.style.setProperty("--line-color", day.style.getPropertyValue("--day-color"));
		}
		dots.setAttribute("role", "img");
		dots.setAttribute("aria-label", title);
		return { at, before, marker: routeMap.addMarker(dots, at.slice(0, 2), { rotationAlignment: "map", pitchAlignment: "map" }) };
	});
	const turn = () => {
		const meters = Math.min(DIRECTION_LENGTH * routeMap.metersPerPixel(), length / 2);
		ends.forEach(({ at, before, marker }) => {
			const [lon, lat] = before(meters);
			const east = (at[0] - lon) * Math.cos((at[1] * Math.PI) / 180);
			marker.setRotation((Math.atan2(east, at[1] - lat) * 180) / Math.PI);
		});
	};
	turn();
	routeMap.map.on("zoom", turn);
}

async function show() {
	const response = await fetch(`${document.body.dataset.path}/daten`, { cache: "no-store" });
	if (response.status === 404) {
		// it has ended in the meantime, the page explains that
		location.reload();
		return;
	}
	if (!response.ok) {
		throw new Error();
	}
	const line = await response.json();
	route = { ...line, distances: cumulativeDistances(line.coordinates) };
	// how difficult they are only matters for a mountain bike
	route.trails = panel.querySelector("#tour-trails") ? trailsOf(route) : [];
	routeMap.setRoute(route.coordinates);
	profile.update(route.coordinates, route.distances, knownSurfaces(route), route.trails);
	detail.show(route);
	pictures.show(true);
	showPlaces();
	showStops();
	showHiddenEnds();
	routeMap.fit(route.coordinates);
}

routeMap.map.on("click", () => places.deselect() || detail.deselect());
document.addEventListener("keydown", (event) => {
	if (event.key === "Escape" && !event.defaultPrevented && !document.querySelector("dialog[open]")) {
		detail.deselect();
	}
});

show().catch(() => {
	const error = document.querySelector("#shared-error");
	error.textContent = "Die Strecke konnte nicht geladen werden. Lade die Seite noch einmal.";
	error.hidden = false;
});
