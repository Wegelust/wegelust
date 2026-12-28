import { formatAscent, formatKilometers, formatMeters } from "./format.js";
import { project } from "./line.js";
import { insertionIndex, stopsAround } from "./stops.js";

/**
 * The parts of the line that are not drawn yet, in either direction. They are added to `drawn`.
 * The way back is often the same as the way there, and the dashes of one would fill the gaps of the other.
 */
function undrawnParts(coordinates, drawn) {
	const parts = [];
	let part = null;
	// the elevation may differ between the directions
	const places = coordinates.map(([lon, lat]) => `${lon},${lat}`);
	for (let i = 1; i < coordinates.length; i++) {
		const [from, to] = [places[i - 1], places[i]];
		const section = from < to ? `${from} ${to}` : `${to} ${from}`;
		if (drawn.has(section)) {
			part = null;
			continue;
		}
		drawn.add(section);
		if (!part) {
			part = [coordinates[i - 1]];
			parts.push(part);
		}
		part.push(coordinates[i]);
	}
	return parts;
}

/** With a sign, because a detour may also be shorter or less hilly than the route. */
function formatDifference(value, format) {
	const sign = value > 0 ? "+" : value < 0 ? "\u2212" : "\u00b1";
	return `${sign}${format(Math.abs(value))}`;
}

function describeDetour(way, replaced) {
	const meters = Math.round((way.distanceMeters - replaced.distanceMeters) / 10) * 10;
	const ascent = Math.round(way.ascentMeters - replaced.ascentMeters);
	return [
		formatDifference(meters, Math.abs(meters) < 1000 ? formatMeters : formatKilometers),
		formatDifference(ascent, formatAscent),
	].join(", ");
}

/** What `show` needs for each remembered place of a tour, if only that was added to its route. */
export function detoursOf(tour, route) {
	const request = (waypoints) => ({ waypoints, mode: "A_TO_B", profile: tour.profile });
	return tour.pois.map(({ id, lon, lat }) => {
		const index = insertionIndex(tour, route, project([lon, lat], route).distanceFromStart);
		const waypoints = tour.waypoints.toSpliced(index, 0, { lon, lat, label: null, poiId: null });
		const [before, place, after] = stopsAround({ ...tour, waypoints }, index);
		return { id, position: [lon, lat], way: request([before, place, after]), replaced: request([before, after]) };
	});
}

/**
 * Shows on the map how the route would run through each remembered place, and how much longer and hillier it would be.
 * `calculate` receives the request for a route and returns it.
 * `onDescribe` receives the texts next to the pins by the id of their place, whenever they may have changed.
 */
export function createDetours(routeMap, calculate, onDescribe) {
	/** What should be visible: each place with the key of the way through it, and that of the part of the route it replaces. */
	let wanted = [];
	/** The requests for the ways by their key. */
	let requests = new Map();
	/** The calculated ways by their key. */
	const known = new Map();
	/** The keys of those without a way. */
	const failed = new Set();
	let routeCoordinates = [];
	let highlighted = null;
	let running = false;
	/** What is written next to the pins, as markers by the id of their place. */
	const labels = new Map();

	const isHighlighted = ({ id }) => id === highlighted;

	function drawLines() {
		const drawn = new Set();
		// the highlighted one comes first, so that it is complete where others share the same road
		routeMap.setDetours(wanted.filter(({ way }) => known.has(way))
			.sort((a, b) => isHighlighted(b) - isHighlighted(a))
			.flatMap((place) => undrawnParts(known.get(place.way).coordinates, drawn)
				.map((coordinates) => ({ coordinates, highlighted: isHighlighted(place) }))));
	}

	function drawLabels() {
		const labelled = wanted.filter(({ way, replaced }) => known.has(way) && known.has(replaced));
		const descriptions = new Map(labelled.map(({ id, way, replaced }) => [id, describeDetour(known.get(way), known.get(replaced))]));
		labels.forEach((marker, id) => {
			if (!descriptions.has(id)) {
				marker.remove();
				labels.delete(id);
			}
		});
		for (const { id, position } of labelled) {
			if (!labels.has(id)) {
				const element = document.createElement("div");
				element.className = "detour-label";
				labels.set(id, routeMap.addMarker(element, position));
			}
			labels.get(id).getElement().textContent = descriptions.get(id);
		}
		highlightLabels();
		placeLabels();
		onDescribe(descriptions);
	}

	function highlightLabels() {
		labels.forEach((marker, id) => marker.getElement().classList.toggle("detour-label--highlighted", id === highlighted));
	}

	/** Which side of the pin is free depends on the zoom. */
	function placeLabels() {
		if (labels.size === 0) {
			return;
		}
		const drawn = new Set();
		const lines = [routeCoordinates, ...wanted.filter(({ way }) => known.has(way)).map(({ way }) => known.get(way).coordinates)]
			.flatMap((coordinates) => undrawnParts(coordinates, drawn));
		routeMap.placeBesidePins([...labels.values()], wanted.map(({ position }) => position), lines);
	}

	/** One after the other, so that the route itself does not have to wait for all of them. */
	async function run() {
		running = true;
		let next;
		while ((next = [...requests].find(([key]) => !known.has(key) && !failed.has(key)))) {
			const [key, request] = next;
			try {
				known.set(key, await calculate(request));
				drawLines();
				drawLabels();
			} catch {
				// it is tried again after the next change
				failed.add(key);
			}
		}
		running = false;
	}

	routeMap.map.on("moveend", placeLabels);

	return {
		/**
		 * Receives the coordinates of the route, and for each place its id, its position, and the requests for the `way` through it
		 * and for the part of the route that is `replaced` by that. Only what has changed is calculated.
		 */
		show(coordinates, places) {
			routeCoordinates = coordinates;
			requests = new Map();
			const keyOf = (request) => {
				const key = JSON.stringify(request);
				requests.set(key, request);
				return key;
			};
			wanted = places.map(({ id, position, way, replaced }) => ({ id, position, way: keyOf(way), replaced: keyOf(replaced) }));
			[...known.keys()].filter((key) => !requests.has(key)).forEach((key) => known.delete(key));
			failed.clear();
			drawLines();
			drawLabels();
			if (!running) {
				run();
			}
		},
		/** Emphasizes the way through one place, or none if the id is null. */
		highlight(id) {
			highlighted = id;
			drawLines();
			highlightLabels();
		},
	};
}
