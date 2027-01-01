import { findTrips, loadSearchProgress, stopSearch } from "./api.js";
import { SUGGESTION_COLORS, SUGGESTION_TEXT_COLORS } from "./colors.js";
import { element } from "./dom.js";
import { formatAscent, formatKilometers } from "./format.js";
import { createLineLabels } from "./line-labels.js";
import { INCOMPLETE_PLACES, iconOf, isLodging, labelOf, titleOf } from "./pois.js";
import { createMissingPlace, createPlace } from "./place-rows.js";
import { showPlaces } from "./place-search.js";
import { panelMessage } from "./reachability.js";
import { remember, remembered } from "./remembered.js";
import { createResultList } from "./result-list.js";
import { createSearchAnimation } from "./search-animation.js";

const PROGRESS_MILLIS = 1000;
const DIRECT = { name: "Direkt", color: SUGGESTION_COLORS[0], textColor: SUGGESTION_TEXT_COLORS[0], dashed: true };
/** Of the variants that approach the limits, best first. */
const APPROACHING = [2, 4, 1].map((color, index) => ({
	name: `Vorschlag ${index + 1}`, color: SUGGESTION_COLORS[color], textColor: SUGGESTION_TEXT_COLORS[color], dashed: false,
}));
/** What the server is doing, and which part of the whole time it takes. */
const STEPS = {
	WAITING: { text: "Eine andere Suche läuft noch, deine beginnt danach …", from: 0, to: 0 },
	WAYS: { text: "Wege werden verglichen …", from: 0, to: 0.75 },
	LODGINGS: { text: "Übernachtungen werden gesucht …", from: 0.75, to: 0.85 },
	ROUTES: { text: "Varianten werden berechnet …", from: 0.85, to: 1 },
};
const PLACES = [["start", "S", "Start"], ["destination", "Z", "Ziel"]];

/** A position on the map has no name. */
const toPlace = (lngLat) => {
	const { lng: lon, lat } = lngLat.wrap();
	return { lon, lat };
};
const samePlace = (a, b) => a?.lon === b?.lon && a?.lat === b?.lat;
const kilometers = (meters) => `${Math.round(meters / 1000).toLocaleString("de-DE")} km`;

/**
 * Plans trips of several days: a form, and the variants that were found for it, in the panel and on the map.
 * `searchStatus` tells when a search has to wait. `createField` makes the fields to search start and destination.
 * `onApply` receives the variant that should be refined and what was asked for. `onReturn` is called to go back to the trip
 * that has already been planned.
 */
export function createTrips(routeMap, bikeProfile, location, searchStatus, createField, { onApply, onReturn }) {
	const section = document.querySelector("#trip");
	const form = document.querySelector("#trip-form");
	const placeList = document.querySelector("#trip-places");
	const hint = document.querySelector("#trip-hint");
	const ridingDays = document.querySelector("#trip-riding-days");
	const supply = form.elements.supply;
	const placesTitle = document.querySelector("#trip-places-title");
	/** These are above the form, next to what each tour needs. */
	const supplyOption = document.querySelector("#trip-supply");
	const lengthOption = document.querySelector("#trip-length");
	const lengthValue = document.querySelector("#trip-length-value");
	const lodgingOption = document.querySelector("#trip-lodging");
	const lodgingValue = document.querySelector("#trip-lodging-value");
	const message = document.querySelector("#trip-message");
	const progressBox = document.querySelector("#trip-progress");
	const progressText = document.querySelector("#trip-progress-text");
	const progressBar = document.querySelector("#trip-progress-bar");
	const resultBox = document.querySelector("#trip-result");
	const resultTitle = document.querySelector("#trip-result-title");
	const resultNote = document.querySelector("#trip-note");
	const problemBox = document.querySelector("#trip-problem");
	const returnButton = document.querySelector("#trip-return");
	const showVariants = document.querySelector("#trip-show-variants");
	const animation = createSearchAnimation(routeMap);
	const labels = createLineLabels(routeMap);
	const results = createResultList(routeMap, document.querySelector("#trip-variants"), {
		isActive: () => active, draw, onSelect: drawLabels,
	});

	let active = false;
	let canReturn = false;
	/** Whether the form is visible, although there are variants. */
	let editing = false;
	const places = { start: null, destination: null };
	let markers = [];
	let result = null;
	let criteria = null;
	let search = null;
	/** Stops telling that the search has to wait. */
	let endStatus = () => {};

	const variants = () => result?.variants ?? [];

	/** Gives each variant its name and how it is drawn. */
	function withLooks(found) {
		const looks = [...APPROACHING];
		return { ...found, variants: found.variants.map((variant) => ({ ...variant, ...(variant.goal === "DIRECT" ? DIRECT : looks.shift()) })) };
	}

	function showMessage(text, isError = false) {
		message.textContent = text;
		message.classList.toggle("message--error", isError);
		message.hidden = !text;
	}

	/** The places can also be set while there are mistakes in the form, then its last valid values stay. */
	function store() {
		// the location of the user is not stored
		const start = places.start && location.isHere(places.start) ? null : places.start;
		remember("trip", { ...places, start, ...(form.checkValidity() ? readForm() : {}) });
	}

	function readForm() {
		const { days, restDays, limits, lodging, supply: supplies } = readCriteria();
		return {
			days, restDays, limits, lodgingTypes: lodging.types, lodgingDistanceMeters: lodging.maxDistanceMeters,
			supply: supplies !== null,
			// without supplies their options stay as they were
			...(supplies && {
				supplyTypes: supplies.types, supplyDistanceMeters: supplies.maxDistanceMeters, supplyGapMeters: supplies.maxGapMeters,
			}),
		};
	}

	function restore() {
		const { trip } = remembered;
		places.start = trip.start;
		places.destination = trip.destination;
		const values = {
			days: trip.days, restDays: trip.restDays, distance: trip.limits.distanceMeters / 1000, ascent: trip.limits.ascentMeters,
			lodgingDistance: trip.lodgingDistanceMeters, maxDistance: trip.supplyDistanceMeters, maxGap: trip.supplyGapMeters / 1000,
		};
		Object.entries(values).forEach(([name, value]) => {
			form.elements[name].value = value;
		});
		supply.checked = trip.supply;
		for (const [name, types] of [["lodgings", trip.lodgingTypes], ["types", trip.supplyTypes]]) {
			form.elements[name].forEach((box) => {
				box.checked = types.includes(box.value);
			});
		}
	}

	/** The form, the progress or the variants. */
	function showView() {
		const searching = search !== null;
		const showResult = !searching && Boolean(result) && !editing && variants().length > 0;
		form.hidden = searching || showResult;
		for (const option of [supplyOption, lengthOption, lodgingOption]) {
			option.hidden = !active || form.hidden;
		}
		placeList.hidden = showResult;
		placesTitle.hidden = showResult;
		progressBox.hidden = !searching;
		resultBox.hidden = !showResult;
		problemBox.hidden = searching || !result?.problem;
		returnButton.hidden = !canReturn || searching;
		showVariants.hidden = !(editing && variants().length > 0);
		hint.hidden = searching || showResult || Boolean(places.start && places.destination);
		hint.textContent = places.start ? "Suche das Ziel oder klicke auf die Karte." : "Suche den Start oder klicke auf die Karte.";
	}

	function showSearch() {
		if (active && search) {
			animation.start(places.start, 0, places.destination);
		} else {
			animation.stop();
		}
	}

	function renderPlaces() {
		markers.forEach((marker) => marker.remove());
		markers = [];
		const pins = new Map();
		placeList.replaceChildren(...PLACES.map(([key, symbol, name]) => {
			if (!places[key]) {
				return createMissingPlace(symbol, name, search ? null : createField({
					name, role: key, locate: key === "start" ? location.locateStart : null,
					// it may have been set on the map in the meantime
					onChoose(place) {
						if (!places[key]) {
							findPlace(key, place);
							placeList.querySelector(".stop__search")?.focus();
						}
					},
				}));
			}
			return createPlace(symbol, name, {
				title: key === "start" && location.isHere(places.start) ? "Mein Standort" : places[key].label ?? name,
				canRemove: search === null,
				createField, edit: {
					role: key, locate: key === "start" ? location.locateStart : null, onChoose: (place) => findPlace(key, place),
				},
				onShow: () => routeMap.focus([places[key].lon, places[key].lat]),
				onHover: (hovered) => pins.get(key)?.classList.toggle("marker--highlighted", hovered),
				onRemove: () => setPlace(key, null),
			});
		}));
		if (!active) {
			return;
		}
		markers = PLACES.filter(([key]) => places[key]).map(([key, symbol, name]) => {
			const pin = element("div", "marker", symbol);
			pin.title = name;
			pins.set(key, pin);
			pin.addEventListener("click", (event) => event.stopPropagation());
			const marker = routeMap.addMarker(pin, [places[key].lon, places[key].lat], { draggable: search === null });
			marker.on("dragend", () => setPlace(key, toPlace(marker.getLngLat())));
			return marker;
		});
	}

	function setPlace(key, place) {
		places[key] = place && { lon: place.lon, lat: place.lat, label: place.label ?? null };
		store();
		clear();
	}

	function findPlace(key, place) {
		setPlace(key, place);
		showPlaces(routeMap, Object.values(places).filter(Boolean));
	}

	function draw() {
		const shown = active ? variants() : [];
		routeMap.setSuggestions(shown.map(({ color, dashed, coordinates }, index) => ({
			coordinates, color, dashed, order: results.order(index),
			highlighted: results.isEmphasized(index), dimmed: results.isDimmed(index),
		})));
		// those of all variants would cover the map
		routeMap.setSupplies(shown.flatMap(({ color, places: stops }, index) => (index !== results.current() ? []
			: stops.map((poi) => ({
				lon: poi.lon, lat: poi.lat, icon: iconOf(poi), title: titleOf(poi), index, color,
				order: isLodging(poi) ? 3 : 2, dimmed: false,
			})))));
	}

	function drawLabels() {
		labels.show(!active ? [] : variants().map(({ name, color, textColor, coordinates }, index) => ({
			coordinates, color, textColor, text: name, strong: index === results.selected(), onClick: () => results.select(index),
		})));
	}

	/** Forgets the variants, and ends a calculation that is still running. */
	function clear() {
		endStatus();
		if (search) {
			search.abort();
			search = null;
			// the server would only finish something nobody waits for
			stopSearch().catch(() => {});
		}
		result = null;
		editing = false;
		problemBox.replaceChildren();
		showMessage("");
		showSearch();
		renderPlaces();
		showView();
		results.clear();
	}

	/** The largest value of a day, and how much that is above the limit. */
	function largest(days, value, limit, unit) {
		const max = Math.round(Math.max(...days.map(value)) / unit);
		const above = max - Math.round(limit / unit);
		return { text: max.toLocaleString("de-DE"), above: above > 0 ? ` (+${above.toLocaleString("de-DE")})` : "" };
	}

	function details({ days, distanceMeters, ascentMeters, longestGapMeters }) {
		const { limits } = criteria;
		const distance = largest(days, ({ fromMeters, toMeters }) => toMeters - fromMeters, limits.distanceMeters, 1000);
		const ascent = largest(days, ({ ascentMeters }) => ascentMeters, limits.ascentMeters, 1);
		return [
			[`Im Schnitt ${kilometers(distanceMeters / days.length)} und ${formatAscent(ascentMeters / days.length)} am Tag`, false],
			[`Längster Tag ${distance.text} km${distance.above}`, distance.above],
			[`Bis ${ascent.text} hm am Tag${ascent.above}`, ascent.above],
			...(longestGapMeters === null ? []
				: [[`Höchstens ${formatKilometers(longestGapMeters)} ohne Verpflegung`, longestGapMeters > criteria.supply?.maxGapMeters]]),
		];
	}

	/** The server does not know the names of the start and the destination. */
	const named = (waypoints) => waypoints
		.with(0, { ...waypoints[0], label: criteria.start.label ?? null })
		.with(-1, { ...waypoints.at(-1), label: criteria.destination.label ?? null });

	function renderVariants() {
		const count = variants().length;
		resultTitle.textContent = `${count} ${count === 1 ? "Variante" : "Varianten"}, ${criteria.days} Tage`;
		const notes = [];
		if (count < APPROACHING.length + 1) {
			notes.push("Weitere Vorschläge wären zu ähnlich oder kämen deinen Angaben weniger nahe.");
		}
		if (result.supplyProblem) {
			notes.push(`Verpflegung ist nicht berücksichtigt. ${result.supplyProblem}`);
		}
		if (!result.covered) {
			notes.push(INCOMPLETE_PLACES);
		}
		resultNote.textContent = notes.join(" ");
		resultNote.hidden = notes.length === 0;
		resultNote.classList.toggle("message--error", Boolean(result.supplyProblem));
		results.show(variants().map((variant) => ({
			color: variant.color,
			title: [
				element("strong", `trip__goal${variant.dashed ? " trip__goal--direct" : ""}`, variant.name),
				element("span", "suggestions__figures trip__figures", `${kilometers(variant.distanceMeters)}, ${formatAscent(variant.ascentMeters)}`),
			],
			details: details(variant),
			onApply: () => onApply({ ...variant, waypoints: named(variant.waypoints) }, criteria),
		})));
	}

	function renderProblem() {
		const { problem } = result;
		problemBox.replaceChildren();
		if (!problem) {
			return;
		}
		problemBox.append(element("strong", "", problem.title), element("span", "", problem.text));
		if (problem.fittingDays) {
			const button = element("button", "button button--outline", `Mit ${problem.fittingDays} Tagen berechnen`);
			button.type = "button";
			button.addEventListener("click", () => {
				form.elements.days.value = problem.fittingDays;
				showRidingDays();
				showValues();
				form.requestSubmit();
			});
			problemBox.append(button);
		}
	}

	function readCriteria() {
		const data = new FormData(form);
		const number = (name) => Math.round(Number(data.get(name)));
		return {
			start: places.start, destination: places.destination, profile: bikeProfile(),
			days: number("days"), restDays: number("restDays"),
			limits: { distanceMeters: number("distance") * 1000, ascentMeters: number("ascent") },
			lodging: { types: data.getAll("lodgings"), maxDistanceMeters: number("lodgingDistance") },
			supply: supply.checked ? {
				types: data.getAll("types"), maxDistanceMeters: number("maxDistance"), maxGapMeters: number("maxGap") * 1000,
			} : null,
		};
	}

	function findMistake({ start, destination, days, restDays, lodging, supply: supplies }) {
		if (!start || !destination) {
			return start ? "Setze zuerst das Ziel." : "Setze zuerst Start und Ziel.";
		}
		if (days - restDays < 2) {
			return "Eine Mehrtagestour braucht mindestens zwei Fahrtage.";
		}
		if (lodging.types.length === 0) {
			return "Wähle mindestens eine Art der Übernachtung aus.";
		}
		return supplies?.types.length === 0 ? "Wähle mindestens eine Art der Verpflegung aus." : null;
	}

	function showRidingDays() {
		const count = Number(form.elements.days.value) - Number(form.elements.restDays.value);
		ridingDays.textContent = `${count > 1 ? `${count} Fahrtage. ` : ""}Bis zu 10 % darüber ist möglich und wird markiert.`;
	}

	/** What is set, next to the names of the options. */
	function showValues() {
		const { days, distance, lodgings } = form.elements;
		lengthValue.textContent = `${days.value} Tage, bis ${distance.value} km`;
		const types = [...lodgings].filter(({ checked }) => checked).map(({ value }) => value);
		lodgingValue.textContent = types.length === lodgings.length ? "Alle Arten"
			: types.length === 1 ? labelOf(types[0]) : types.length === 0 ? "Keine Art" : `${types.length} Arten`;
	}

	function showProgress({ step, done }) {
		const { text, from, to } = STEPS[step] ?? STEPS.WAYS;
		progressText.textContent = text;
		progressBar.value = Math.max(progressBar.value, from + (to - from) * (done ?? 0));
	}

	/** Asks how far the calculation is until it has ended. */
	async function followProgress(signal) {
		while (!signal.aborted && search?.signal === signal) {
			try {
				const progress = await loadSearchProgress(signal);
				if (progress.step && search?.signal === signal) {
					showProgress(progress);
				}
			} catch {
				// only a hint, the calculation tells about problems itself
			}
			await new Promise((resolve) => setTimeout(resolve, PROGRESS_MILLIS));
		}
	}

	form.addEventListener("submit", async (event) => {
		event.preventDefault();
		store();
		const wanted = readCriteria();
		const mistake = findMistake(wanted);
		clear();
		if (mistake) {
			showMessage(mistake, true);
			return;
		}
		criteria = wanted;
		const current = new AbortController();
		search = current;
		progressBar.value = 0;
		showProgress({ step: "WAYS", done: 0 });
		renderPlaces();
		showView();
		routeMap.fit([places.start, places.destination].map(({ lon, lat }) => [lon, lat]), { animate: true });
		showSearch();
		followProgress(current.signal);
		endStatus = searchStatus.follow(current.signal, clear);
		try {
			const found = await findTrips(wanted, current.signal);
			if (current.signal.aborted) {
				return;
			}
			result = withLooks(found);
			renderVariants();
			renderProblem();
		} catch (error) {
			if (error.name !== "AbortError") {
				showMessage(panelMessage(error), true);
			}
		} finally {
			if (search === current) {
				endStatus();
				search = null;
				showSearch();
				renderPlaces();
				showView();
				problemBox.scrollIntoView({ block: "nearest" });
				draw();
				drawLabels();
				if (active && variants().length > 0) {
					routeMap.fit(variants().flatMap(({ coordinates }) => coordinates));
				}
			}
		}
	});

	document.querySelector("#trip-cancel").addEventListener("click", clear);
	document.querySelector("#trip-edit").addEventListener("click", () => {
		editing = true;
		showView();
	});
	showVariants.addEventListener("click", () => {
		editing = false;
		showView();
	});
	returnButton.addEventListener("click", onReturn);
	lengthOption.addEventListener("input", () => {
		showRidingDays();
		showValues();
	});
	lodgingOption.addEventListener("change", showValues);
	supplyOption.addEventListener("change", ({ target }) => {
		// whoever changes the settings wants them to apply
		supply.checked ||= target !== supply;
	});

	restore();
	showValues();
	showRidingDays();

	return {
		/**
		 * The variants are kept while hidden, unless the trip starts or ends somewhere else. Nobody has chosen the `presetStart`,
		 * so it does not replace another one.
		 */
		setActive(newActive, { start: chosenStart, presetStart, destination, planned = false } = {}) {
			const start = chosenStart ?? (places.start ? null : presetStart);
			if (active && !newActive) {
				results.endHover();
			}
			active = newActive;
			canReturn = planned;
			section.hidden = !active;
			const changed = active && ((start && !samePlace(start, places.start)) || (destination && !samePlace(destination, places.destination)));
			if (changed) {
				places.start = start ? { lon: start.lon, lat: start.lat, label: start.label ?? null } : places.start;
				places.destination = destination ? { lon: destination.lon, lat: destination.lat, label: destination.label ?? null } : places.destination;
				clear();
				return;
			}
			renderPlaces();
			showView();
			showSearch();
			draw();
			drawLabels();
		},
		/** Selects the variant at the point, or sets the start and the destination. */
		clickMap({ point, lngLat }) {
			if (search) {
				return;
			}
			const index = results.at(point);
			if (index !== null) {
				results.select(index);
			} else if (results.selected() !== null) {
				results.select(null);
			} else {
				const missing = PLACES.find(([key]) => !places[key]);
				if (missing) {
					setPlace(missing[0], toPlace(lngLat));
				}
			}
		},
		hasVariants: () => variants().length > 0,
		/** They depend on the kind of bike. */
		clear,
	};
}
