import { dayColor, dayParts, dayTextColor, plainParts } from "./days.js";
import { formatClock, formatDate } from "./departure.js";
import { createLineLabels } from "./line-labels.js";
import { indexAt, part } from "./line.js";
import { sectionsWith, showSurfaces, showTrails, trailsWith } from "./surfaces.js";

/** Close enough to follow a short climb, but its surroundings stay visible. Longer ones are shown from further away. */
const PLACE_ZOOM = 14;
/** The corners of a frame around a route. */
const FIT_ICON = `<svg viewBox="0 0 20 20" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
	<path d="M2 6V2h4M14 2h4v4M18 14v4h-4M6 18H2v-4"/><path d="M6 13c1-6 3 0 4-3s2-4 4-3"/>
</svg>`;

/**
 * Connects the surfaces, pauses and climbs of the selected tour in the panel with the map and the elevation profile.
 * Pauses and climbs are read from the panel, which has them as distances from the start. `isPlain` tells whether the route has a
 * single color, and `onSelect` is called after a day has been selected or deselected.
 */
export function createTourDetail(routeMap, profile, panel, { isPlain = () => false, onSelect = () => {} } = {}) {
	let route = null;
	let pauses = [];
	/** Of a trip, otherwise empty. */
	let days = [];
	const dayLabels = createLineLabels(routeMap);
	/** The place that was clicked stays emphasized until it is clicked again. */
	let pinned = null;
	let hovered = null;
	let hoveredSurface = null;
	let hoveredTrail = null;

	const coordinateAt = (meters) => route.coordinates[indexAt(route.distances, meters)].slice(0, 2);
	const range = ({ dataset }) => ({ from: Number(dataset.from), to: Number(dataset.to) });

	function section(place) {
		const { from, to } = range(place);
		return route.coordinates.slice(indexAt(route.distances, from), indexAt(route.distances, to) + 1);
	}

	/** Each day has its color, the selected one shows its slopes. */
	function showDays() {
		if (!route || days.length === 0) {
			dayLabels.show([]);
			return;
		}
		const index = days.findIndex(({ item }) => item === pinned);
		const selected = index === -1 ? null : index;
		routeMap.setRouteParts(isPlain() ? plainParts(route, days, selected) : dayParts(route, days, selected, routeMap.metersPerPixel()));
		profile.setDays(days.map((day) => ({ ...day, faded: selected !== null && day.index !== selected })));
		dayLabels.show(days.map(({ from, to, name, color, textColor, item }) => ({
			coordinates: part(route, from, to), text: name, color, textColor, strong: item === pinned, onClick: () => pin(item),
		})));
	}

	/** Emphasizes the pinned place, and the one that is hovered. */
	function showEmphasis() {
		const places = [...new Set([pinned, hovered])].filter(Boolean);
		pauses.forEach(({ marker, item }) => marker.getElement().classList.toggle("marker--highlighted", places.includes(item)));
		// the days have their own colors
		const emphasized = places.filter(({ dataset }) => !dataset.day);
		routeMap.setSections([...emphasized.filter(({ dataset }) => dataset.from).map(section), ...sectionsWith(route, hoveredSurface), ...trailsWith(route, hoveredTrail)]);
		profile.emphasize(emphasized.map((place) => (place.dataset.from ? range(place) : { at: Number(place.dataset.at) })));
	}

	function hover(place) {
		if (place !== hovered) {
			hovered = place;
			showEmphasis();
		}
	}

	function hoverSurface(surface) {
		if (surface !== hoveredSurface) {
			hoveredSurface = surface;
			profile.highlightSurface(surface);
			showEmphasis();
		}
	}

	function hoverTrail(trail) {
		if (trail !== hoveredTrail) {
			hoveredTrail = trail;
			profile.highlightTrail(trail);
			showEmphasis();
		}
	}

	const fitRoute = () => routeMap.fit(route.coordinates, { animate: true });
	const { setVisible: showFitButton } = routeMap.addButton("Ganze Tour zeigen", FIT_ICON, fitRoute);

	/** Ends the selection of a place without moving the map. False if none was selected. */
	function deselect() {
		if (!pinned) {
			return false;
		}
		pinned = null;
		// the pointer may still be there, but the place should look deselected
		hovered = null;
		panel.querySelectorAll(".place[aria-pressed]").forEach((item) => item.setAttribute("aria-pressed", false));
		showDays();
		showEmphasis();
		onSelect();
		return true;
	}

	/** Moves the map to the place, or back to the whole route if it was selected before. */
	function pin(place) {
		if (pinned === place) {
			deselect();
			fitRoute();
			return;
		}
		pinned = place;
		panel.querySelectorAll(".place").forEach((item) => item.setAttribute("aria-pressed", item === pinned));
		showDays();
		showEmphasis();
		onSelect();
		const coordinates = place.dataset.from ? section(place) : [coordinateAt(Number(place.dataset.at))];
		routeMap.fit(coordinates, { animate: true, maxZoom: PLACE_ZOOM });
	}

	const placeOf = ({ target }) => (route && target.closest(".place")) || null;
	for (const event of ["mouseover", "focusin"]) {
		panel.addEventListener(event, (e) => hover(placeOf(e)));
	}
	panel.addEventListener("mouseleave", () => hover(null));
	panel.addEventListener("focusout", ({ relatedTarget }) => {
		if (!panel.contains(relatedTarget)) {
			hover(null);
		}
	});
	panel.addEventListener("click", (event) => {
		const place = placeOf(event);
		if (place) {
			pin(place);
		}
	});

	function showSurfacesOf(newRoute) {
		const surfaces = panel.querySelector("#tour-surfaces");
		if (surfaces) {
			showSurfaces(surfaces, newRoute, hoverSurface);
		} else {
			hoverSurface(null);
		}
		const trails = panel.querySelector("#tour-trails");
		if (trails) {
			showTrails(trails, newRoute, hoverTrail);
		} else {
			hoverTrail(null);
		}
	}

	return {
		deselect,
		/** The days of a trip with their distances from the start. */
		days: () => days.map(({ item, from, to }) => ({ number: Number(item.dataset.day), from, to })),
		/** The number of the day that is looked at, or null. */
		selectedDay: () => Number(days.find(({ item }) => item === pinned)?.item.dataset.day) || null,
		/** Has to be called when the colors of the route have changed. */
		redraw: showDays,
		/** Tells when each day begins and ends. */
		showTimes(times) {
			for (const { item } of days) {
				const time = times.find(({ number }) => number === Number(item.dataset.day));
				item.querySelector("[data-day-time]").textContent = time
					? `${formatDate(time.start)}, ${formatClock(time.start)} bis ${formatClock(time.end)} Uhr` : "";
			}
		},
		/** Has to be called after the surfaces of the shown route have been found. */
		surfacesFound: () => showSurfacesOf(route),
		/** Has to be called after the panel has changed. Null removes everything from the map. */
		show(newRoute) {
			pinned = null;
			hovered = null;
			showEmphasis();
			pauses.forEach(({ marker }) => marker.remove());
			pauses = [];
			route = newRoute;
			days = route ? [...panel.querySelectorAll("[data-day]")].map((item, index) => {
				const [color, textColor] = [dayColor(index), dayTextColor(index)];
				item.style.setProperty("--day-color", color);
				item.style.setProperty("--day-text-color", textColor);
				return { item, index, color, textColor, name: `Tag ${item.dataset.day}`, ...range(item) };
			}) : [];
			showDays();
			showFitButton(Boolean(route));
			showSurfacesOf(route);
			if (!route) {
				profile.setPlaces([], []);
				return;
			}
			pauses = [...panel.querySelectorAll("[data-at]")].map((item) => {
				const pin = document.createElement("div");
				pin.className = "marker marker--pause";
				pin.title = item.dataset.label;
				return { item, marker: routeMap.addMarker(pin, coordinateAt(Number(item.dataset.at))) };
			});
			profile.setPlaces([...panel.querySelectorAll("[data-climb]")].map(range),
				pauses.map(({ item }) => Number(item.dataset.at)));
		},
	};
}
