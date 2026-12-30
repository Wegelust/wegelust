import { findSuggestions, loadSearchProgress, stopSearch } from "./api.js";
import { formatAscent, formatKilometers } from "./format.js";
import { REMOVE_ICON } from "./icons.js";
import { INCOMPLETE_PLACES, iconOf, nameOf, titleOf } from "./pois.js";
import { createMissingPlace } from "./place-rows.js";
import { SUGGESTION_COLORS } from "./route-map.js";
import { createSearchAnimation } from "./search-animation.js";

/** Of the supplies in the description of a round trip. */
const MAX_NAMES = 4;
const SEARCHING = "Das dauert meist unter einer Minute, bei langen Runden bis zu zweieinhalb.";
const percent = new Intl.NumberFormat("de-DE", { style: "percent", maximumFractionDigits: 0 });

function element(name, className, text) {
	const result = document.createElement(name);
	result.className = className;
	result.textContent = text;
	return result;
}

/** Tells whether the round trips lead to supplies nevertheless. */
function describeSupplyProblem({ partly, reason }) {
	const result = element("span", "message__part", "");
	result.append(
		element("strong", "", partly ? "Verpflegung ist nicht in allen Runden berücksichtigt." : "Verpflegung ist in diesen Runden nicht berücksichtigt"),
		partly ? ` ${reason}` : ` und fehlt deshalb auf der Karte. ${reason}`,
	);
	return result;
}

/**
 * Suggests round trips from the location of the user, if that is known, or from a point on the map. Connects their lines on
 * the map with the list in the panel. Hovering one side emphasizes the other one. Clicking either selects a round trip, the
 * others step back. `onApply` receives the one that should be refined, and the supplies that were asked for or null.
 */
export function createSuggestions(routeMap, bikeProfile, location, onApply) {
	const { map } = routeMap;
	const section = document.querySelector("#suggestions");
	const form = document.querySelector("#suggestion-form");
	const button = form.querySelector("[type=submit]");
	const hint = document.querySelector("#suggestion-start");
	const placeList = document.querySelector("#suggestion-places");
	const status = document.querySelector("#suggestion-status");
	const list = document.querySelector("#suggestion-list");
	const supply = form.elements.supply;
	const supplyOptions = document.querySelector("#suggestion-supply");
	const animation = createSearchAnimation(routeMap);
	const supplyLabel = routeMap.createLabel();

	let active = false;
	let start = null;
	/** While the browser looks for the location, to start there. */
	let locating = false;
	let marker = null;
	let suggestions = [];
	/** Indexes of the round trip below the pointer or with the focus, and of the chosen one. */
	let highlighted = null;
	let selected = null;
	let search = null;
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

	/** The best one is on top of the others, but below the selected and the highlighted one. */
	function order(index) {
		if (index === highlighted) {
			return 2;
		}
		return index === selected ? 1 : -index;
	}

	function drawLines() {
		routeMap.setSuggestions(active ? suggestions.map(({ coordinates }, index) => {
			const emphasized = index === highlighted || index === selected;
			return {
				coordinates, color: SUGGESTION_COLORS[index], order: order(index),
				highlighted: emphasized, dimmed: selected !== null && !emphasized,
			};
		}) : []);
		routeMap.setSupplies(active ? suggestions.flatMap(({ supply: result }, index) =>
			(result?.stops ?? []).map((poi) => ({
				lon: poi.lon, lat: poi.lat, icon: iconOf(poi), title: titleOf(poi), index, color: SUGGESTION_COLORS[index],
				order: order(index), dimmed: selected !== null && index !== highlighted && index !== selected,
			}))) : []);
	}

	function highlight(index) {
		if (index === highlighted) {
			return;
		}
		highlighted = index;
		[...list.children].forEach((item, i) => item.classList.toggle("is-highlighted", i === index));
		drawLines();
	}

	function select(index) {
		selected = index;
		[...list.children].forEach((item, i) => {
			item.classList.toggle("is-selected", i === index);
			item.querySelector(".suggestions__choose").setAttribute("aria-pressed", i === index);
			item.querySelector(".suggestions__apply").hidden = i !== index;
		});
		list.children[index]?.scrollIntoView({ block: "nearest" });
		showHint();
		drawLines();
	}

	/** They took a while to calculate, so that a click next to them must not discard them. */
	const keepsStart = () => search !== null || suggestions.length > 0;

	function showHint() {
		if (selected !== null) {
			hint.textContent = "Klicke neben die Runden, um die Auswahl aufzuheben.";
		} else if (keepsStart()) {
			hint.textContent = "Ziehe den Startpunkt auf der Karte, um von dort neue Runden zu suchen.";
		} else {
			hint.textContent = start
				? "Klicke auf die Karte, um den Startpunkt zu ändern."
				: "Klicke auf die Karte, um den Startpunkt zu setzen.";
		}
	}

	/** Tells while the search has to wait for those of others. */
	async function tellWaiting(signal) {
		let waiting = false;
		do {
			await new Promise((resolve) => setTimeout(resolve, 1000));
			if (signal.aborted || search?.signal !== signal) {
				return;
			}
			const { step } = await loadSearchProgress(signal).catch(() => ({}));
			if (search?.signal !== signal) {
				return;
			}
			if (waiting !== (step === "WAITING")) {
				waiting = !waiting;
				showStatus(waiting ? "Eine andere Suche läuft noch, deine beginnt danach." : SEARCHING);
			}
		} while (waiting);
	}

	/** Resolves when the server has stopped the search. */
	function clear() {
		let stopped = Promise.resolve();
		if (search) {
			search.abort();
			search = null;
			// the server would only finish something nobody waits for
			stopped = stopSearch().catch(() => {});
		}
		showSearch();
		suggestions = [];
		list.replaceChildren();
		showStatus("");
		button.disabled = false;
		highlightOnMap(null);
		select(null);
		return stopped;
	}

	function createStart() {
		const item = element("li", "stop", "");
		const remove = element("button", "icon-button", "");
		remove.innerHTML = REMOVE_ICON;
		remove.type = "button";
		remove.setAttribute("aria-label", "Start entfernen");
		remove.addEventListener("click", () => {
			start = null;
			clear();
			renderStart();
		});
		item.append(element("span", "stop__symbol", "S"),
			element("span", "stop__name", location.isHere(start) ? "Mein Standort" : "Start"), remove);
		return item;
	}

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
			start = place ? { lon: place.lon, lat: place.lat, label: null, poiId: null } : null;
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
			: createMissingPlace("S", "Start", {
				locate: location.locateStart,
				// it may have been set on the map in the meantime
				onLocated: (position) => start ?? setStart(position),
			}));
		if (!active || !start) {
			return;
		}
		const pin = element("div", "marker", "S");
		pin.title = "Start";
		pin.addEventListener("click", (event) => event.stopPropagation());
		marker = routeMap.addMarker(pin, [start.lon, start.lat], { draggable: true });
		marker.on("dragend", () => setStart(marker.getLngLat().wrap()));
	}

	/** Replaces round trips from the previous start by new ones. */
	async function setStart({ lng, lat }) {
		const searchAgain = keepsStart();
		start = { lon: lng, lat, label: null, poiId: null };
		const stopped = clear();
		renderStart();
		if (searchAgain) {
			// otherwise it could stop the new search
			await stopped;
			form.requestSubmit();
		}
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
				const { longestGapMeters, halfway, fits, stops } = suggestion.supply;
				if (stops.length > 0) {
					const names = stops.slice(0, MAX_NAMES)
						.map((stop) => `${nameOf(stop)} (${formatKilometers(stop.distanceFromStart)})`);
					const more = stops.length > MAX_NAMES ? ` und ${stops.length - MAX_NAMES} weitere` : "";
					result.push([`Verpflegung: ${names.join(", ")}${more}`, false]);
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

	function render(criteria) {
		list.replaceChildren(...suggestions.map((suggestion, index) => {
			const item = element("li", "suggestions__item", "");
			item.style.setProperty("--suggestion-color", SUGGESTION_COLORS[index]);
			const choose = element("button", "suggestions__choose", "");
			choose.type = "button";
			choose.append(
				element("span", "suggestions__figures",
					`${formatKilometers(suggestion.distanceMeters)}, ${formatAscent(suggestion.ascentMeters)}`),
				...details(suggestion, criteria).map(([text, deviates]) =>
					element("span", `suggestions__detail${deviates ? " suggestions__detail--deviates" : ""}`, text)),
			);
			choose.setAttribute("aria-pressed", false);
			choose.addEventListener("click", () => select(index === selected ? null : index));
			const apply = element("button", "button suggestions__apply", "Zum Planen übernehmen");
			apply.type = "button";
			apply.hidden = true;
			apply.addEventListener("click", () => onApply(suggestion, criteria.supply));
			for (const event of ["mouseenter", "focusin"]) {
				item.addEventListener(event, () => highlight(index));
			}
			for (const event of ["mouseleave", "focusout"]) {
				item.addEventListener(event, () => highlight(null));
			}
			item.append(choose, apply);
			return item;
		}));
	}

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

	/** Tells the name of a supply below the pointer. Null removes it. */
	function showSupply(place) {
		if (place) {
			supplyLabel.setLngLat(place.lngLat).setText(place.title).addTo(map);
		} else {
			supplyLabel.remove();
		}
	}

	/** The supplies belong to their round trip. */
	const suggestionAt = (point, place = routeMap.supplyAt(point)) => place?.index ?? routeMap.suggestionAt(point);

	function highlightOnMap(index, place = null) {
		showSupply(place);
		map.getCanvas().style.cursor = index === null ? "" : "pointer";
		highlight(index);
	}

	map.on("mousemove", ({ point, originalEvent }) => {
		if (active && suggestions.length > 0 && !originalEvent.buttons && !map.isMoving()) {
			const place = routeMap.supplyAt(point);
			highlightOnMap(suggestionAt(point, place), place);
		}
	});
	for (const event of ["mouseout", "movestart"]) {
		map.on(event, () => active && highlightOnMap(null));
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
		showStatus(SEARCHING);
		tellWaiting(current.signal);
		try {
			const result = await findSuggestions(criteria, current.signal);
			if (current.signal.aborted) {
				return;
			}
			suggestions = result.suggestions;
			const notes = [`Die besten ${suggestions.length} von ${result.calculated} berechneten Runden.`];
			if (criteria.ways !== "ANY" && suggestions[0]?.riddenShare === null) {
				notes.push("Ohne Aufzeichnungen ist nicht bekannt, welche Strecken du schon gefahren bist.");
			}
			if (!result.covered) {
				notes.push(INCOMPLETE_PLACES);
			}
			showStatus(notes.join(" "), Boolean(result.supplyProblem));
			if (result.supplyProblem) {
				status.append(describeSupplyProblem(result.supplyProblem));
			}
			render(criteria);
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
				highlightOnMap(null);
			}
			active = newActive;
			section.hidden = !active;
			renderStart();
			if (active && !start) {
				chooseStart(defaultStart);
			}
			drawLines();
			showSearch();
		},
		/** Selects the round trip at the point. Next to them it ends the selection. It only sets the start without round trips. */
		clickMap({ point, lngLat }) {
			const index = suggestionAt(point);
			if (index !== null) {
				select(index);
			} else if (selected !== null) {
				select(null);
			} else if (!keepsStart()) {
				setStart(lngLat.wrap());
			}
		},
		/** The suggestions depend on the kind of bike. */
		clear,
	};
}
