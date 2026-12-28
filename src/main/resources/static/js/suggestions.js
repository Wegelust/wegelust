import { findSuggestions } from "./api.js";
import { formatAscent, formatKilometers } from "./format.js";
import { createSearchAnimation } from "./search-animation.js";

const START_KEY = "radtour.start";
const percent = new Intl.NumberFormat("de-DE", { style: "percent", maximumFractionDigits: 0 });

function storedStart() {
	try {
		return JSON.parse(localStorage.getItem(START_KEY));
	} catch {
		return null;
	}
}

function element(name, className, text) {
	const result = document.createElement(name);
	result.className = className;
	result.textContent = text;
	return result;
}

/** Suggests round trips. `onChoose` receives the suggestion that should be refined. */
export function createSuggestions(routeMap, bikeProfile, onChoose) {
	const section = document.querySelector("#suggestions");
	const form = document.querySelector("#suggestion-form");
	const button = form.querySelector("[type=submit]");
	const hint = document.querySelector("#suggestion-start");
	const status = document.querySelector("#suggestion-status");
	const list = document.querySelector("#suggestion-list");
	const supply = form.elements.supply;
	const supplyOptions = document.querySelector("#suggestion-supply");
	const animation = createSearchAnimation(routeMap);

	let active = false;
	let start = storedStart();
	let marker = null;
	let suggestions = [];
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

	function drawLines(highlighted = -1) {
		routeMap.setSuggestions(active ? suggestions.map(({ coordinates }) => coordinates) : [], highlighted);
	}

	function clear() {
		search?.abort();
		search = null;
		showSearch();
		suggestions = [];
		list.replaceChildren();
		showStatus("");
		button.disabled = false;
		drawLines();
	}

	function renderStart() {
		marker?.remove();
		marker = null;
		hint.textContent = start
			? "Klicke auf die Karte, um den Startpunkt zu ändern."
			: "Klicke auf die Karte, um den Startpunkt zu setzen.";
		if (!active || !start) {
			return;
		}
		const pin = element("div", "marker", "S");
		pin.title = "Start";
		pin.addEventListener("click", (event) => event.stopPropagation());
		marker = routeMap.addMarker(pin, [start.lon, start.lat], { draggable: true });
		marker.on("dragend", () => setStart(marker.getLngLat().wrap()));
	}

	function setStart({ lng, lat }) {
		start = { lon: lng, lat, label: null, poiId: null };
		localStorage.setItem(START_KEY, JSON.stringify(start));
		clear();
		renderStart();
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
				const { longestGapMeters, halfway, fits } = suggestion.supply;
				const middle = criteria.supply.halfway ? `, ${halfway ? "eine" : "keine"} etwa zur Hälfte` : "";
				result.push([`Verpflegung: höchstens ${formatKilometers(longestGapMeters)} ohne Stelle${middle}`, !fits]);
			} else {
				result.push(["Verpflegung konnte nicht geprüft werden", true]);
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
			const choose = element("button", "suggestions__choose", "");
			choose.type = "button";
			choose.append(
				element("span", "suggestions__figures",
					`${formatKilometers(suggestion.distanceMeters)}, ${formatAscent(suggestion.ascentMeters)}`),
				...details(suggestion, criteria).map(([text, deviates]) =>
					element("span", `suggestions__detail${deviates ? " suggestions__detail--deviates" : ""}`, text)),
			);
			choose.addEventListener("click", () => onChoose(suggestion));
			for (const event of ["mouseenter", "focus"]) {
				choose.addEventListener(event, () => drawLines(index));
			}
			for (const event of ["mouseleave", "blur"]) {
				choose.addEventListener(event, () => drawLines());
			}
			item.append(choose);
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
			showStatus(notes.join(" "));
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
				button.disabled = false;
			}
		}
	});

	// browsers may restore the previous choice when the page is reloaded
	showSupplyOptions();

	return {
		/** The suggestions are kept while hidden, so that another one can be chosen later. */
		setActive(newActive, defaultStart) {
			active = newActive;
			section.hidden = !active;
			start ??= defaultStart ? { ...defaultStart, label: null, poiId: null } : null;
			renderStart();
			drawLines();
			showSearch();
		},
		setStart,
		/** The suggestions depend on the kind of bike. */
		clear,
	};
}
