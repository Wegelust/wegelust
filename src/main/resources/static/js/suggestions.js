import { findSuggestions, stopSearch } from "./api.js";
import { SUGGESTION_COLORS, token } from "./colors.js";
import { element } from "./dom.js";
import { commonRange, createElevationPreview } from "./elevation-preview.js";
import { formatAscent, formatKilometers } from "./format.js";
import { cumulativeDistances } from "./line.js";
import { INCOMPLETE_PLACES, iconOf, labelOf, nameOf, titleOf } from "./pois.js";
import { remember, remembered } from "./remembered.js";
import { createResultList } from "./result-list.js";
import { createSearchAnimation } from "./search-animation.js";
import { createSurfacesPreview, showSurfaces, showTrails, trailsOf, unpavedMeters } from "./surfaces.js";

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

/** From known to new ways, in the order of the slider. */
const WAYS = ["KNOWN", "SOME_NEW", "MANY_NEW", "NEW"];
/** Only its ends are labeled, screen readers tell all of them. */
const WAYS_NAMES = ["Bekannt", "Etwas neu", "Viel neu", "Möglichst neu"];
/** Less than this is hardly noticed, for example the way across a yard. */
const MIN_UNPAVED = 100;

const isSamePlace = (a, b) => a?.lon === b?.lon && a?.lat === b?.lat;

/** Why no round trip leads to trails, for mountain bikes. */
const MISSING_TRAILS = {
	NONE_NEARBY: "In der Nähe gibt es keine passenden Trails.",
	IMPORTING: "Die Trails werden gerade importiert. Danach werden die Vorschläge besser.",
	NO_DATA: "Für dieses Gebiet kennt Wegelust noch keine Trails. Der Admin kann die Region ergänzen.",
};

/**
 * Suggests round trips from the start of a route that has no other waypoints yet, in a block of the panel that can be opened.
 * Connects their lines on the map with the list there. Hovering one side emphasizes the other one. Clicking either selects a
 * round trip, the others step back. `onApply` receives the one that should be refined.
 * `wantedStops` tells where they should lead to supplies. `onDistance` receives their length in kilometers whenever it changes,
 * and `onSearch` is called before a search. `onOpen` is called when the block is opened without a start.
 * `onHold` is called whenever `hint` may have changed.
 * `searchStatus` tells when a search has to wait.
 * `onSelect` receives the selected one with its `color`, or null if none is visible. `onHoverSurface` and `onHoverTrail`
 * receive what is below the pointer in its lists, or null. `isSupplyOpen` tells whether the popover of a supply is open.
 */
export function createSuggestions(routeMap, bikeProfile, searchStatus, {
	wantedStops, onDistance, onSearch, onOpen, onHold, onApply, onSelect, onHoverSurface, onHoverTrail, isSupplyOpen,
}) {
	const section = document.querySelector("#suggestions");
	const form = document.querySelector("#suggestion-form");
	const button = form.querySelector("[type=submit]");
	const buttonText = document.querySelector("#suggestion-submit");
	const summary = document.querySelector("#suggestion-summary");
	const measures = document.querySelector("#suggestion-measures");
	const slider = document.querySelector("#suggestion-novelty");
	const status = document.querySelector("#suggestion-status");
	const animation = createSearchAnimation(routeMap);
	const results = createResultList(routeMap, document.querySelector("#suggestion-list"), {
		isActive: () => active, draw: drawLines, onSelect() {
			onHold();
			showSelected();
		},
		isOpen: isSupplyOpen,
	});

	/** Whether the block can be used, and whether it is open as well. */
	let available = false;
	let active = false;
	let start = null;
	let isMtb = false;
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
	const isHolding = () => active && (search !== null || suggestions.length > 0);

	/** What was wanted is only one line above the round trips. */
	function setCompact(compact) {
		measures.hidden = compact;
		summary.hidden = !compact;
	}

	function showButton() {
		const again = suggestions.length > 0;
		buttonText.textContent = again ? "Noch einmal würfeln" : "Würfeln";
		button.classList.toggle("button--outline", again);
		button.disabled = search !== null;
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
		showButton();
		setCompact(false);
		results.clear();
		return stopped;
	}

	/** Replaces round trips from the previous start by new ones. */
	async function setStart(newStart) {
		if (isSamePlace(start, newStart)) {
			// it may have a name now
			start = newStart;
			return;
		}
		const searchAgain = isHolding() && newStart;
		start = newStart;
		const stopped = clear();
		if (searchAgain) {
			// otherwise it could stop the new search
			await stopped;
			if (isSamePlace(start, newStart) && active) {
				form.requestSubmit();
			}
		}
	}

	function update() {
		if (active) {
			results.endHover();
		}
		active = available && section.open;
		if (active && !start) {
			onOpen();
		}
		drawLines();
		showSearch();
		showSelected();
		onHold();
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
		if (criteria.stops.length > 0) {
			if (suggestion.supply) {
				const { stops, alternatives, missing } = suggestion.supply;
				for (const { types, meters } of missing) {
					result.push([`${types.length === 1 ? labelOf(types[0]) : "Verpflegung"} um km ${Math.round(meters / 1000)} fehlt`, true]);
				}
				if (stops.length > 0 && alternatives.length === 0) {
					result.push(["Keine Alternative in der Nähe der Stopps", false]);
				}
			} else {
				result.push(["Verpflegung nicht berücksichtigt", true]);
			}
		}
		if (suggestion.riddenShare !== null) {
			result.push([`${percent.format(1 - suggestion.riddenShare)} neu für dich`, false]);
		}
		// others look for it
		if (criteria.profile.startsWith("ROAD") && unpavedMeters(suggestion) >= MIN_UNPAVED) {
			result.push([`${formatKilometers(unpavedMeters(suggestion))} unbefestigt`, false]);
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
		}),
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
			ways: WAYS[slider.value],
			stops: wantedStops(),
		};
	}

	const showDistance = () => onDistance(Number(form.elements.distance.value));

	function showLevel() {
		slider.setAttribute("aria-valuetext", WAYS_NAMES[slider.value]);
	}

	function showUsualDistance() {
		form.elements.distance.value = remembered.loop[isMtb ? "mtbDistanceMeters" : "distanceMeters"] / 1000;
		showDistance();
	}

	function rememberForm() {
		if (form.checkValidity()) {
			const { distanceMeters, distanceToleranceMeters, ascentMeters, ascentToleranceMeters, ways } = readCriteria();
			remember("loop", {
				[isMtb ? "mtbDistanceMeters" : "distanceMeters"]: distanceMeters, distanceToleranceMeters, ascentMeters, ascentToleranceMeters, ways,
			});
		}
	}

	function describeWish({ distanceMeters, distanceToleranceMeters, ascentMeters, ascentToleranceMeters }) {
		const distance = element("strong", "", `${distanceMeters / 1000} ± ${distanceToleranceMeters / 1000} km`);
		return [distance, ascentMeters === null ? ", Höhenmeter egal" : `, ${ascentMeters} ± ${ascentToleranceMeters} hm`];
	}

	form.elements.distance.addEventListener("input", showDistance);
	form.addEventListener("change", rememberForm);
	slider.addEventListener("input", showLevel);
	document.querySelector("#suggestion-edit").addEventListener("click", () => {
		setCompact(false);
		form.elements.distance.focus();
	});
	section.addEventListener("toggle", update);

	form.addEventListener("submit", async (event) => {
		event.preventDefault();
		clear();
		if (!start) {
			showStatus("Setze zuerst den Start.", true);
			return;
		}
		const criteria = readCriteria();
		onSearch();
		const current = new AbortController();
		search = current;
		searchedDistance = criteria.distanceMeters;
		showButton();
		routeMap.fit(animation.area(start, searchedDistance), { animate: true });
		showSearch();
		onHold();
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
			// everything is new then
			if (criteria.ways === "KNOWN" && suggestions[0]?.riddenShare === null) {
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
			document.querySelector("#suggestion-wish").replaceChildren(...describeWish(criteria));
			setCompact(true);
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
				showButton();
				onHold();
			}
		}
	});

	const { distanceToleranceMeters, ascentMeters, ascentToleranceMeters, ways } = remembered.loop;
	form.elements.distanceTolerance.value = distanceToleranceMeters / 1000;
	form.elements.ascent.value = ascentMeters ?? "";
	form.elements.ascentTolerance.value = ascentToleranceMeters;
	slider.value = WAYS.indexOf(ways);
	showLevel();
	showUsualDistance();

	return {
		/**
		 * Shows the block for a route that only has this start, or none yet. It is not available with null.
		 * The suggestions are kept while hidden, so that another one can be chosen after going back.
		 */
		show(route) {
			available = route !== null;
			section.hidden = !available;
			if (available) {
				setStart(route.start ?? null);
			}
			update();
		},
		/** Round trips with a mountain bike are shorter. */
		setBike(bike) {
			if (isMtb !== (bike === "MTB")) {
				isMtb = bike === "MTB";
				showUsualDistance();
			}
		},
		/** Whether a click on the map belongs to the round trips instead of adding a waypoint. */
		isHolding,
		/** What can be done on the map with the round trips, or null without any. */
		hint() {
			if (!isHolding()) {
				return null;
			}
			return results.selected() === null ? "Ziehe den Start auf der Karte, um von dort neue Runden zu suchen."
				: "Klicke neben die Runden, um die Auswahl aufzuheben.";
		},
		/** Selects the round trip at the point. Next to them it ends the selection. */
		clickMap({ point }) {
			const index = results.at(point);
			if (index !== null) {
				results.select(index);
			} else if (results.selected() !== null) {
				results.select(null);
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
