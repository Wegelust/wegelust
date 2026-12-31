import { findSuggestions, stopSearch } from "./api.js";
import { SUGGESTION_COLORS, token } from "./colors.js";
import { element } from "./dom.js";
import { commonRange, createElevationPreview } from "./elevation-preview.js";
import { formatAscent, formatKilometers } from "./format.js";
import { cumulativeDistances } from "./line.js";
import { INCOMPLETE_PLACES, iconOf, nameOf, titleOf } from "./pois.js";
import { createMissingPlace, createPlace } from "./place-rows.js";
import { showPlaces } from "./place-search.js";
import { createResultList } from "./result-list.js";
import { createSearchAnimation } from "./search-animation.js";
import { createSurfacesPreview, showSurfaces, showTrails, trailsOf } from "./surfaces.js";

/** A position on the map has no name. */
const toPlace = (lngLat) => {
	const { lng: lon, lat } = lngLat.wrap();
	return { lon, lat };
};

const percent = new Intl.NumberFormat("de-DE", { style: "percent", maximumFractionDigits: 0 });

/** The supplies of a round trip and their alternatives, which it does not lead to. */
export const suppliesOf = ({ supply }) => (supply
	? [...supply.stops, ...supply.alternatives.map((poi) => ({ ...poi, isAlternative: true }))] : []);

/** Alternatives look like the remembered places they become. */
const ALTERNATIVE_COLOR = token("--color-sign");

/** Tells whether the round trips lead to supplies nevertheless. */
function describeSupplyProblem({ partly, reason }) {
	const result = element("span", "message__part", "");
	result.append(
		element("strong", "", partly ? "Verpflegung ist nicht in allen Runden berücksichtigt." : "Verpflegung ist in diesen Runden nicht berücksichtigt"),
		partly ? ` ${reason}` : ` und fehlt deshalb auf der Karte. ${reason}`,
	);
	return result;
}

/** The usual length of a round trip in kilometers. */
const DISTANCE = 60;
const MTB_DISTANCE = 30;

/** Why no round trip leads to trails, for mountain bikes. */
const MISSING_TRAILS = {
	NONE_NEARBY: "In der Nähe gibt es keine passenden Trails.",
	IMPORTING: "Die Trails werden gerade importiert. Danach werden die Vorschläge besser.",
	NO_DATA: "Für dieses Gebiet kennt Wegelust noch keine Trails. Der Admin kann die Region ergänzen.",
};

/**
 * Suggests round trips from the location of the user, if that is known, or from a point on the map. Connects their lines on
 * the map with the list in the panel. Hovering one side emphasizes the other one. Clicking either selects a round trip, the
 * others step back. `onApply` receives the one that should be refined, and the supplies that were asked for or null.
 * `searchStatus` tells when a search has to wait. `createField` makes the field to search the start.
 * `onSelect` receives the selected one with its `color`, or null if none is visible. `onHoverSurface` and `onHoverTrail`
 * receive what is below the pointer in its lists, or null. `isSupplyOpen` tells whether the popover of a supply is open.
 */
export function createSuggestions(routeMap, bikeProfile, location, searchStatus, createField, {
	onApply, onSelect, onHoverSurface, onHoverTrail, isSupplyOpen,
}) {
	const section = document.querySelector("#suggestions");
	const form = document.querySelector("#suggestion-form");
	const button = form.querySelector("[type=submit]");
	const hint = document.querySelector("#suggestion-start");
	const placeList = document.querySelector("#suggestion-places");
	const status = document.querySelector("#suggestion-status");
	const supply = form.elements.supply;
	const supplyOptions = document.querySelector("#suggestion-supply");
	const animation = createSearchAnimation(routeMap);
	const results = createResultList(routeMap, document.querySelector("#suggestion-list"), {
		isActive: () => active, draw: drawLines, onSelect() {
			showHint();
			showSelected();
		},
		isOpen: isSupplyOpen,
	});

	let active = false;
	let start = null;
	/** While the browser looks for the location, to start there. */
	let locating = false;
	let marker = null;
	let suggestions = [];
	let search = null;
	/** Stops telling that the search has to wait. */
	let endStatus = () => {};
	/** Whether the map has made room for the elevation profile, which appears with the first selected round trip. */
	let madeRoom = false;
	/** Length of the round trips that are being calculated. */
	let searchedDistance = 0;

	/** The search continues while the suggestions are hidden, but then it must not cover the map. */
	function showSearch() {
		if (active && search) {
			animation.start(start, searchedDistance);
		} else {
			animation.stop();
		}
	}

	function showStatus(message, isError = false) {
		status.textContent = message;
		status.classList.toggle("message--error", isError);
		status.hidden = !message;
	}

	function drawLines() {
		routeMap.setSuggestions(active ? suggestions.map(({ coordinates }, index) => ({
			coordinates, color: SUGGESTION_COLORS[index], order: results.order(index),
			highlighted: results.isEmphasized(index), dimmed: results.isDimmed(index),
		})) : []);
		routeMap.setSupplies(active ? suggestions.flatMap((suggestion, index) => suppliesOf(suggestion)
			// those of all round trips would cover the map
			.filter(({ isAlternative }) => !isAlternative || index === results.selected()).map((poi) => ({
				id: poi.id, lon: poi.lon, lat: poi.lat, icon: iconOf(poi), title: poi.isAlternative ? `Alternative: ${titleOf(poi)}` : titleOf(poi),
				index, color: poi.isAlternative ? ALTERNATIVE_COLOR : SUGGESTION_COLORS[index],
				// where there is little space the supply is more important
				order: results.order(index) - (poi.isAlternative ? 0.5 : 0), dimmed: results.isDimmed(index),
			}))) : []);
	}

	function showSelected() {
		const selected = active ? suggestions[results.selected()] ?? null : null;
		onSelect(selected);
		if (selected && !madeRoom) {
			madeRoom = true;
			routeMap.fit(suggestions.flatMap(({ coordinates }) => coordinates), { animate: true });
		}
	}

	/** They took a while to calculate, so that a click next to them must not discard them. */
	const keepsStart = () => search !== null || suggestions.length > 0;

	function showHint() {
		if (results.selected() !== null) {
			hint.textContent = "Klicke neben die Runden, um die Auswahl aufzuheben.";
		} else if (keepsStart()) {
			hint.textContent = "Ziehe den Startpunkt auf der Karte, um von dort neue Runden zu suchen.";
		} else {
			hint.textContent = start
				? "Klicke auf die Karte oder auf den Namen, um den Startpunkt zu ändern."
				: "Suche den Start oder klicke auf die Karte.";
		}
	}

	/** Resolves when the server has stopped the search. */
	function clear() {
		endStatus();
		let stopped = Promise.resolve();
		if (search) {
			search.abort();
			search = null;
			// the server would only finish something nobody waits for
			stopped = stopSearch().catch(() => {});
		}
		showSearch();
		suggestions = [];
		showStatus("");
		button.disabled = false;
		results.clear();
		return stopped;
	}

	const createStart = () => createPlace("S", "Start", {
		title: location.isHere(start) ? "Mein Standort" : start.label ?? "Start",
		createField, edit: { role: "start", locate: location.locateStart, onChoose: findStart },
		onShow: () => routeMap.focus([start.lon, start.lat]),
		onHover: (hovered) => marker?.getElement().classList.toggle("marker--highlighted", hovered),
		onRemove() {
			start = null;
			clear();
			renderStart();
		},
	});

	/** Starts at the location if the browser does not have to ask for it, or else at the given place, if any. */
	async function chooseStart(otherwise) {
		if (locating) {
			return;
		}
		let position = null;
		if (await location.isAllowed()) {
			locating = true;
			renderStart();
			position = await location.findStart();
			locating = false;
		}
		// the user may have been faster
		if (!start) {
			const place = position ? { lon: position.lng, lat: position.lat } : otherwise;
			start = place ? { lon: place.lon, lat: place.lat, label: place.label ?? null, poiId: null } : null;
			if (active && position && !routeMap.isVisible([position.lng, position.lat])) {
				routeMap.focus([position.lng, position.lat]);
			}
		}
		renderStart();
	}

	function renderStart() {
		marker?.remove();
		marker = null;
		showHint();
		placeList.replaceChildren(start ? createStart() : locating
			? createMissingPlace("S", "Standort wird gesucht …")
			: createMissingPlace("S", "Start", createField({
				name: "Start", role: "start", locate: location.locateStart,
				// it may have been set on the map in the meantime
				onChoose: (place) => start ?? findStart(place),
			})));
		if (!active || !start) {
			return;
		}
		const pin = element("div", "marker", "S");
		pin.title = "Start";
		pin.addEventListener("click", (event) => event.stopPropagation());
		marker = routeMap.addMarker(pin, [start.lon, start.lat], { draggable: true });
		marker.on("dragend", () => setStart(toPlace(marker.getLngLat())));
	}

	/** Replaces round trips from the previous start by new ones. */
	async function setStart({ lon, lat, label = null }) {
		const searchAgain = keepsStart();
		start = { lon, lat, label, poiId: null };
		const stopped = clear();
		renderStart();
		if (searchAgain) {
			// otherwise it could stop the new search
			await stopped;
			form.requestSubmit();
		}
	}

	function findStart(place) {
		setStart(place);
		showPlaces(routeMap, [place]);
	}

	/** The supplies are icons in the elevation, which screen readers do not know. */
	function describeSupplies(stops) {
		const names = stops.map((poi) => `${nameOf(poi)} (${formatKilometers(poi.distanceFromStart)})`);
		return element("span", "visually-hidden", `Verpflegung: ${names.join(", ")}`);
	}

	function createPreview(suggestion, range) {
		const stops = suggestion.supply?.stops ?? [];
		const elevation = createElevationPreview(suggestion, range, stops.map((poi) => ({
			icon: iconOf(poi), title: `${titleOf(poi)}, bei ${formatKilometers(poi.distanceFromStart)}`, distanceFromStart: poi.distanceFromStart,
		})));
		return [elevation, ...createSurfacesPreview(suggestion), stops.length > 0 && describeSupplies(stops)].filter(Boolean);
	}

	function details(suggestion, criteria) {
		const result = [];
		if (!suggestion.distanceFits) {
			result.push(["Länge außerhalb des Spielraums", true]);
		}
		if (!suggestion.ascentFits) {
			result.push(["Höhenmeter außerhalb des Spielraums", true]);
		}
		if (criteria.supply) {
			if (suggestion.supply) {
				const { longestGapMeters, halfway, fits, stops, alternatives } = suggestion.supply;
				if (stops.length > 0 && alternatives.length === 0) {
					result.push(["Keine Alternative in der Nähe der Strecke", false]);
				}
				if (criteria.supply.halfway && !halfway) {
					result.push(["Keine Verpflegung etwa zur Hälfte", true]);
				}
				if (criteria.supply.maxGapMeters !== null) {
					result.push([`Höchstens ${formatKilometers(longestGapMeters)} ohne Verpflegung`, !fits && longestGapMeters > criteria.supply.maxGapMeters]);
				}
			} else {
				result.push(["Verpflegung nicht berücksichtigt", true]);
			}
		}
		if (suggestion.riddenShare !== null) {
			result.push([`${percent.format(suggestion.riddenShare)} schon gefahren`, false]);
		}
		return result;
	}

	/** What the ways are made of and how difficult the trails are, only visible while the round trip is selected. */
	function createWays(suggestion) {
		const surfaces = element("section", "surfaces surfaces--compact suggestions__ways");
		surfaces.append(element("h3", "surfaces__title", "Untergrund"));
		showSurfaces(surfaces, suggestion, onHoverSurface);
		const trails = element("section", "surfaces surfaces--compact suggestions__ways");
		const title = element("h3", "surfaces__title", "Trails ");
		title.append(element("span", "hint surfaces__hardest"));
		trails.append(title);
		showTrails(trails, suggestion, onHoverTrail);
		return [surfaces, trails];
	}

	const createResult = (suggestion, index, criteria, range) => ({
		color: suggestion.color,
		title: [element("span", "suggestions__figures",
			`${formatKilometers(suggestion.distanceMeters)}, ${formatAscent(suggestion.ascentMeters)}`)],
		preview: createPreview(suggestion, range),
		details: details(suggestion, criteria),
		more: createWays(suggestion),
		// the server does not know the name of the start
		onApply: () => onApply({
			...suggestion, waypoints: suggestion.waypoints.with(0, { ...suggestion.waypoints[0], label: criteria.start.label }),
		}, criteria.supply),
	});

	function readCriteria() {
		const data = new FormData(form);
		const meters = (name) => Math.round(Number(data.get(name)) * 1000);
		return {
			start,
			profile: bikeProfile(),
			distanceMeters: meters("distance"),
			distanceToleranceMeters: meters("distanceTolerance"),
			ascentMeters: data.get("ascent") === "" ? null : Number(data.get("ascent")),
			ascentToleranceMeters: Number(data.get("ascentTolerance")),
			ways: data.get("ways"),
			supply: supply.checked ? {
				types: data.getAll("types"),
				maxDistanceMeters: Number(data.get("maxDistance")),
				maxGapMeters: data.has("regular") ? meters("maxGap") : null,
				halfway: data.has("halfway"),
			} : null,
		};
	}

	function showSupplyOptions() {
		supplyOptions.hidden = !supply.checked;
		// hidden fields must not prevent the form from being submitted
		supplyOptions.disabled = !supply.checked;
	}

	supply.addEventListener("change", showSupplyOptions);

	form.addEventListener("submit", async (event) => {
		event.preventDefault();
		clear();
		if (!start) {
			showStatus("Setze zuerst den Startpunkt.", true);
			return;
		}
		const criteria = readCriteria();
		if (criteria.supply?.types.length === 0) {
			showStatus("Wähle mindestens eine Art der Verpflegung aus.", true);
			return;
		}
		if (criteria.supply && !criteria.supply.halfway && criteria.supply.maxGapMeters === null) {
			showStatus("Wähle aus, wo die Verpflegung liegen soll.", true);
			return;
		}
		const current = new AbortController();
		search = current;
		searchedDistance = criteria.distanceMeters;
		button.disabled = true;
		routeMap.fit(animation.area(start, searchedDistance), { animate: true });
		showSearch();
		showHint();
		endStatus = searchStatus.follow(current.signal, clear);
		try {
			const result = await findSuggestions(criteria, current.signal);
			if (current.signal.aborted) {
				return;
			}
			suggestions = result.suggestions.map((suggestion, index) => ({
				...suggestion, color: SUGGESTION_COLORS[index], distances: cumulativeDistances(suggestion.coordinates),
				// how difficult they are only matters for a mountain bike
				trails: criteria.profile.startsWith("MTB") ? trailsOf(suggestion) : [],
			}));
			madeRoom = false;
			const notes = [`Die besten ${suggestions.length} von ${result.calculated} berechneten Runden.`];
			if (criteria.ways !== "ANY" && suggestions[0]?.riddenShare === null) {
				notes.push("Ohne Aufzeichnungen ist nicht bekannt, welche Strecken du schon gefahren bist.");
			}
			if (result.missingTrails) {
				notes.push(MISSING_TRAILS[result.missingTrails]);
			}
			if (!result.covered) {
				notes.push(INCOMPLETE_PLACES);
			}
			showStatus(notes.join(" "), Boolean(result.supplyProblem));
			if (result.supplyProblem) {
				status.append(describeSupplyProblem(result.supplyProblem));
			}
			const range = commonRange(suggestions);
			results.show(suggestions.map((suggestion, index) => createResult(suggestion, index, criteria, range)));
			drawLines();
			if (active) {
				routeMap.fit(suggestions.flatMap(({ coordinates }) => coordinates));
			}
		} catch (error) {
			if (error.name !== "AbortError") {
				showStatus(error.message, true);
			}
		} finally {
			if (search === current) {
				endStatus();
				search = null;
				showSearch();
				showHint();
				button.disabled = false;
			}
		}
	});

	// browsers may restore the previous choice when the page is reloaded
	showSupplyOptions();

	return {
		/** The suggestions are kept while hidden, so that another one can be chosen later. */
		setActive(newActive, defaultStart) {
			if (active) {
				results.endHover();
			}
			active = newActive;
			section.hidden = !active;
			renderStart();
			if (active && !start) {
				chooseStart(defaultStart);
			}
			drawLines();
			showSearch();
			showSelected();
		},
		/** Round trips with a mountain bike are shorter. What the user has entered stays. */
		setBike(bike) {
			const { distance } = form.elements;
			const usual = distance.value === distance.defaultValue;
			distance.defaultValue = bike === "MTB" ? MTB_DISTANCE : DISTANCE;
			if (usual) {
				distance.value = distance.defaultValue;
			}
		},
		/** Selects the round trip at the point. Next to them it ends the selection. It only sets the start without round trips. */
		clickMap({ point, lngLat }) {
			const index = results.at(point);
			if (index !== null) {
				results.select(index);
			} else if (results.selected() !== null) {
				results.select(null);
			} else if (!keepsStart()) {
				setStart(toPlace(lngLat));
			}
		},
		/** Selects the round trip of the supply at the point. Returns that supply, or null if there is none. */
		selectSupply(point) {
			const place = active ? routeMap.supplyAt(point) : null;
			if (!place) {
				return null;
			}
			// its popover appears instead
			results.hideLabel();
			if (results.selected() !== place.index) {
				results.select(place.index);
			}
			return suppliesOf(suggestions[place.index]).find(({ id }) => id === place.id);
		},
		/** The suggestions depend on the kind of bike. */
		clear,
	};
}
