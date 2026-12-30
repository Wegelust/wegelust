import { findTrips, loadSearchProgress, stopSearch } from "./api.js";
import { formatAscent, formatKilometers } from "./format.js";
import { REMOVE_ICON } from "./icons.js";
import { createLineLabels } from "./line-labels.js";
import { INCOMPLETE_PLACES, iconOf, isLodging, titleOf } from "./pois.js";
import { createMissingPlace } from "./place-rows.js";
import { remember, remembered } from "./remembered.js";
import { SUGGESTION_COLORS } from "./route-map.js";
import { createSearchAnimation } from "./search-animation.js";

const PROGRESS_MILLIS = 1000;
const DIRECT = { name: "Direkt", color: SUGGESTION_COLORS[0], textColor: "#ffffff", dashed: true };
/** Of the variants that approach the limits, best first. */
const APPROACHING = [[2, "#ffffff"], [4, "#ffffff"], [1, "#10281c"]].map(([color, textColor], index) => ({
	name: `Vorschlag ${index + 1}`, color: SUGGESTION_COLORS[color], textColor, dashed: false,
}));
/** What the server is doing, and which part of the whole time it takes. */
const STEPS = {
	WAITING: { text: "Eine andere Suche läuft noch, deine beginnt danach …", from: 0, to: 0 },
	WAYS: { text: "Wege werden verglichen …", from: 0, to: 0.75 },
	LODGINGS: { text: "Übernachtungen werden gesucht …", from: 0.75, to: 0.85 },
	ROUTES: { text: "Varianten werden berechnet …", from: 0.85, to: 1 },
};
const PLACES = [["start", "S", "Start"], ["destination", "Z", "Ziel"]];

function element(name, className, text = "") {
	const result = document.createElement(name);
	result.className = className;
	result.textContent = text;
	return result;
}

const samePlace = (a, b) => a?.lon === b?.lon && a?.lat === b?.lat;
const kilometers = (meters) => `${Math.round(meters / 1000).toLocaleString("de-DE")} km`;

/**
 * Plans trips of several days: a form, and the variants that were found for it, in the panel and on the map.
 * `onApply` receives the variant that should be refined and what was asked for. `onReturn` is called to go back to the trip
 * that has already been planned.
 */
export function createTrips(routeMap, bikeProfile, location, { onApply, onReturn }) {
	const { map } = routeMap;
	const section = document.querySelector("#trip");
	const form = document.querySelector("#trip-form");
	const placeList = document.querySelector("#trip-places");
	const hint = document.querySelector("#trip-hint");
	const ridingDays = document.querySelector("#trip-riding-days");
	const supply = form.elements.supply;
	const supplyOptions = document.querySelector("#trip-supply");
	const message = document.querySelector("#trip-message");
	const progressBox = document.querySelector("#trip-progress");
	const progressText = document.querySelector("#trip-progress-text");
	const progressBar = document.querySelector("#trip-progress-bar");
	const resultBox = document.querySelector("#trip-result");
	const resultTitle = document.querySelector("#trip-result-title");
	const resultNote = document.querySelector("#trip-note");
	const list = document.querySelector("#trip-variants");
	const problemBox = document.querySelector("#trip-problem");
	const returnButton = document.querySelector("#trip-return");
	const showVariants = document.querySelector("#trip-show-variants");
	const animation = createSearchAnimation(routeMap);
	const labels = createLineLabels(routeMap);
	const placeLabel = routeMap.createLabel();

	let active = false;
	let canReturn = false;
	/** Whether the form is visible, although there are variants. */
	let editing = false;
	const places = { start: null, destination: null };
	let markers = [];
	let result = null;
	let criteria = null;
	let highlighted = null;
	let selected = null;
	let search = null;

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
		placeList.hidden = showResult;
		progressBox.hidden = !searching;
		resultBox.hidden = !showResult;
		problemBox.hidden = searching || !result?.problem;
		returnButton.hidden = !canReturn || searching;
		showVariants.hidden = !(editing && variants().length > 0);
		hint.hidden = searching || showResult || Boolean(places.start && places.destination);
		hint.textContent = places.start ? "Klicke auf die Karte, um das Ziel zu setzen." : "Klicke auf die Karte, um den Startpunkt zu setzen.";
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
		placeList.replaceChildren(...PLACES.map(([key, symbol, name]) => {
			if (!places[key]) {
				return createMissingPlace(symbol, name, key === "start" ? {
					locate: location.locateStart,
					// it may have been set on the map in the meantime
					onLocated: (position) => places.start ?? setPlace("start", position),
				} : {});
			}
			const item = element("li", "stop");
			const remove = element("button", "icon-button");
			remove.innerHTML = REMOVE_ICON;
			remove.type = "button";
			remove.disabled = search !== null;
			remove.setAttribute("aria-label", `${name} entfernen`);
			remove.addEventListener("click", () => setPlace(key, null));
			item.append(element("span", "stop__symbol", symbol),
				element("span", "stop__name", key === "start" && location.isHere(places.start) ? "Mein Standort" : name), remove);
			return item;
		}));
		if (!active) {
			return;
		}
		markers = PLACES.filter(([key]) => places[key]).map(([key, symbol, name]) => {
			const pin = element("div", "marker", symbol);
			pin.title = name;
			pin.addEventListener("click", (event) => event.stopPropagation());
			const marker = routeMap.addMarker(pin, [places[key].lon, places[key].lat], { draggable: search === null });
			marker.on("dragend", () => setPlace(key, marker.getLngLat().wrap()));
			return marker;
		});
	}

	function setPlace(key, position) {
		places[key] = position && { lon: position.lng, lat: position.lat };
		store();
		clear();
	}

	const order = (index) => (index === highlighted ? 2 : index === selected ? 1 : -index);

	function draw() {
		const shown = active ? variants() : [];
		const isDimmed = (index) => selected !== null && index !== highlighted && index !== selected;
		routeMap.setSuggestions(shown.map(({ color, dashed, coordinates }, index) => ({
			coordinates, color, dashed, order: order(index),
			highlighted: index === highlighted || index === selected, dimmed: isDimmed(index),
		})));
		// those of all variants would cover the map
		routeMap.setSupplies(shown.flatMap(({ color, places: stops }, index) => (index !== (highlighted ?? selected) ? []
			: stops.map((poi) => ({
				lon: poi.lon, lat: poi.lat, icon: iconOf(poi), title: titleOf(poi), index, color,
				order: isLodging(poi) ? 3 : 2, dimmed: false,
			})))));
	}

	function drawLabels() {
		labels.show(!active ? [] : variants().map(({ name, color, textColor, coordinates }, index) => ({
			coordinates, color, textColor, text: name, strong: index === selected, onClick: () => select(index),
		})));
	}

	function highlight(index) {
		if (index !== highlighted) {
			highlighted = index;
			[...list.children].forEach((item, i) => item.classList.toggle("is-highlighted", i === index));
			draw();
		}
	}

	function select(index) {
		selected = index;
		[...list.children].forEach((item, i) => {
			item.classList.toggle("is-selected", i === index);
			item.querySelector(".suggestions__choose").setAttribute("aria-pressed", i === index);
			item.querySelector(".suggestions__apply").hidden = i !== index;
		});
		list.children[index]?.scrollIntoView({ block: "nearest" });
		draw();
		drawLabels();
	}

	/** Forgets the variants, and ends a calculation that is still running. */
	function clear() {
		if (search) {
			search.abort();
			search = null;
			// the server would only finish something nobody waits for
			stopSearch().catch(() => {});
		}
		result = null;
		editing = false;
		list.replaceChildren();
		problemBox.replaceChildren();
		showMessage("");
		showPlace(null);
		highlighted = null;
		showSearch();
		renderPlaces();
		showView();
		select(null);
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
		list.replaceChildren(...variants().map((variant, index) => {
			const { name, color, dashed } = variant;
			const item = element("li", "suggestions__item");
			item.style.setProperty("--suggestion-color", color);
			const choose = element("button", "suggestions__choose");
			choose.type = "button";
			choose.setAttribute("aria-pressed", false);
			choose.append(
				element("strong", `trip__goal${dashed ? " trip__goal--direct" : ""}`, name),
				element("span", "suggestions__figures trip__figures", `${kilometers(variant.distanceMeters)}, ${formatAscent(variant.ascentMeters)}`),
				...details(variant).map(([text, deviates]) =>
					element("span", `suggestions__detail${deviates ? " suggestions__detail--deviates" : ""}`, text)),
			);
			choose.addEventListener("click", () => select(index === selected ? null : index));
			const apply = element("button", "button suggestions__apply", "Zum Planen übernehmen");
			apply.type = "button";
			apply.hidden = true;
			apply.addEventListener("click", () => onApply(variant, criteria));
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
			return start ? "Setze zuerst das Ziel auf der Karte." : "Setze zuerst Start und Ziel auf der Karte.";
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

	function showSupplyOptions() {
		supplyOptions.hidden = !supply.checked;
		// hidden fields must not prevent the form from being submitted
		supplyOptions.disabled = !supply.checked;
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
				showMessage(error.message, true);
			}
		} finally {
			if (search === current) {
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
	supply.addEventListener("change", showSupplyOptions);
	form.addEventListener("input", showRidingDays);

	function showPlace(place) {
		if (place) {
			placeLabel.setLngLat(place.lngLat).setText(place.title).addTo(map);
		} else {
			placeLabel.remove();
		}
	}

	const variantAt = (point, place = routeMap.supplyAt(point)) => place?.index ?? routeMap.suggestionAt(point);

	map.on("mousemove", ({ point, originalEvent }) => {
		if (active && variants().length > 0 && !originalEvent.buttons && !map.isMoving()) {
			const place = routeMap.supplyAt(point);
			const index = variantAt(point, place);
			showPlace(place);
			map.getCanvas().style.cursor = index === null ? "" : "pointer";
			highlight(index);
		}
	});
	for (const event of ["mouseout", "movestart"]) {
		map.on(event, () => {
			if (active) {
				showPlace(null);
				highlight(null);
			}
		});
	}

	restore();
	showSupplyOptions();
	showRidingDays();

	return {
		/** The variants are kept while hidden, unless the trip starts or ends somewhere else. */
		setActive(newActive, { start, destination, planned = false } = {}) {
			if (active && !newActive) {
				showPlace(null);
				highlight(null);
				map.getCanvas().style.cursor = "";
			}
			active = newActive;
			canReturn = planned;
			section.hidden = !active;
			const changed = active && ((start && !samePlace(start, places.start)) || (destination && !samePlace(destination, places.destination)));
			if (changed) {
				places.start = start ? { lon: start.lon, lat: start.lat } : places.start;
				places.destination = destination ? { lon: destination.lon, lat: destination.lat } : places.destination;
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
			const index = variantAt(point);
			if (index !== null) {
				select(index);
			} else if (selected !== null) {
				select(null);
			} else {
				const missing = PLACES.find(([key]) => !places[key]);
				if (missing) {
					setPlace(missing[0], lngLat.wrap());
				}
			}
		},
		hasVariants: () => variants().length > 0,
		/** They depend on the kind of bike. */
		clear,
	};
}
