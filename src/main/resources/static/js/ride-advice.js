import { formatArrival, formatClock, formatDate } from "./departure.js";
import { element } from "./dom.js";
import { formatKilometers } from "./format.js";
import { labelOf } from "./pois.js";

const icon = (path) => `<svg class="ride-advice__icon" viewBox="0 0 20 20" aria-hidden="true">${path}</svg>`;
const RAIN = icon(`<path d="M6 12.5a3.25 3.25 0 0 1-.2-6.5A4.4 4.4 0 0 1 14 7a2.8 2.8 0 0 1 .5 5.5zM7 15l-.8 2M10.5 15l-.8 2M14 15l-.8 2"/>`);
const WIND = icon(`<path d="M2.5 8h9a2.25 2.25 0 1 0-2.2-2.7M2.5 11h12.3a2.25 2.25 0 1 1-2.2 2.7M2.5 14h6"/>`);
const MOON = icon(`<path d="M15.5 12A6.5 6.5 0 0 1 8 4.5a6.5 6.5 0 1 0 7.5 7.5z"/>`);
const SHOP = icon(`<path d="M3.5 8.5v8h13v-8M2.5 8.5 4 3.5h12l1.5 5zM8 16.5v-4h4v4"/>`);
const BED = icon(`<path d="M2.5 16V5M2.5 13.5h15V16M17.5 13.5V11A2.5 2.5 0 0 0 15 8.5H8.5v5M5.5 10.5h0"/>`);
const SUN = icon(`<circle cx="10" cy="10" r="3.25"/><path d="M10 2.5v1.75M10 15.75v1.75M2.5 10h1.75M15.75 10h1.75M4.7 4.7l1.25 1.25M14.05 14.05l1.25 1.25M15.3 4.7l-1.25 1.25M5.95 14.05 4.7 15.3"/>`);
const STORM = icon(`<path d="M6 11.5A3.25 3.25 0 0 1 5.8 5 4.4 4.4 0 0 1 14 6a2.8 2.8 0 0 1 .5 5.5M10.5 9 8 13h3.5L9.5 17"/>`);

const ICONS = {
	THUNDERSTORM: STORM, GUSTS: WIND, LIGHT_EVENING: MOON, LIGHT_MORNING: MOON, LIGHT_ALWAYS: MOON, RAIN, LATE_ARRIVAL: BED, CLOSED: SHOP, UV: SUN,
};
const WEATHER = ["THUNDERSTORM", "GUSTS", "RAIN", "UV"];
const WIND_FROM = { HEAD: "von vorn", TAIL: "von hinten", LEFT: "von links", RIGHT: "von rechts" };

/** As many as there often are. */
const PLACEHOLDERS = 3;
export const SLOW_TEXT = "Dauert gerade etwas länger …";

const number = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 1 });
const whole = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 0 });
const wholeKilometers = (meters) => whole.format(meters / 1000);

/** Wherever there is weather its source has to be, with both links. */
export function showSource(target, fetched) {
	const link = (text, url) => {
		const result = element("a", "", text);
		result.href = url;
		result.target = "_blank";
		result.rel = "noopener noreferrer";
		return result;
	};
	target.replaceChildren("Wetterdaten von ", link("Open-Meteo.com", "https://open-meteo.com/"), " (",
		link("CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/deed.de"), "), umgerechnet",
		fetched ? `, Stand ${new Date(fetched).toLocaleTimeString("de-DE", { hour: "numeric", minute: "2-digit" })} Uhr` : "");
}

const nameOf = ({ name }, type) => name ?? (type ? labelOf(type) : "Ort");

/** When the place opens or closes next, for example "bis 18:00 Uhr". */
const until = (place) => (place.until ? `${formatArrival(place.until, place.arrival)} Uhr` : null);

/** What is known about a place at the arrival, for its popup. That it is not known is told as well. */
export function describePlace(place) {
	const arrival = `Ankunft ${formatClock(place.arrival)} Uhr`;
	if (place.state === "UNKNOWN") {
		return `${arrival}, ob dann offen ist, ist nicht bekannt`;
	}
	const change = until(place);
	return place.state === "OPEN" ? `${arrival}, offen${change ? ` bis ${change}` : ""}` : `${arrival}, geschlossen${change ? ` bis ${change}` : ""}`;
}

function titleOf({ kind, wind, place, start }, type) {
	switch (kind) {
		case "THUNDERSTORM": return "Gewitter";
		case "GUSTS": return `Böen ${WIND_FROM[wind]}`;
		case "RAIN": return "Regenjacke";
		case "UV": return "UV-Strahlung";
		case "LIGHT_EVENING":
		case "LIGHT_MORNING":
		case "LIGHT_ALWAYS": return "Licht";
		default: break;
	}
	const name = nameOf(place, type);
	if (place.state === "UNKNOWN") {
		return `Späte Ankunft: ${name}`;
	}
	if (place.state === "OPEN") {
		return `${name} schließt um ${formatClock(place.until)} Uhr`;
	}
	if (place.since) {
		return `${name} ist schon geschlossen`;
	}
	return place.until && formatArrival(place.until, start) === formatClock(place.until)
		? `${name} öffnet erst um ${formatClock(place.until)} Uhr` : `${name} ist geschlossen`;
}

function detailOf({ kind, start, end, from, to, place }) {
	const first = formatClock(start);
	const last = formatClock(end);
	switch (kind) {
		case "LIGHT_EVENING": return `ab ${first} Uhr, letzte ${formatKilometers(to - from)}`;
		case "LIGHT_MORNING": return `bis ${last} Uhr, erste ${formatKilometers(to - from)}`;
		case "LIGHT_ALWAYS": return `${first} bis ${last} Uhr, die ganze Strecke`;
		case "CLOSED":
		case "LATE_ARRIVAL":
			return `Ankunft ${first} Uhr, km ${wholeKilometers(from)}, ${place.openingHours ?? "Öffnungszeiten unbekannt"}`;
		default: return `${first === last ? first : `${first} bis ${last}`} Uhr, km ${wholeKilometers(from)} bis ${wholeKilometers(to)}`;
	}
}

function valueOf({ kind, value, place }) {
	switch (kind) {
		case "GUSTS": return `${whole.format(value)} km/h`;
		case "RAIN": return `${number.format(value)} mm/h`;
		case "UV": return `Index ${whole.format(value)}`;
		case "CLOSED":
		case "LATE_ARRIVAL": return place.state === "CLOSED" && place.since ? `seit ${formatClock(place.since)}` : "";
		default: return "";
	}
}

/** What can be said about the weather when there is nothing to care about. */
const describeQuiet = ({ dry, littleWind }) => `${dry ? "Trocken" : "Höchstens leichter Regen"}, ${littleWind ? "wenig Wind" : "etwas Wind"}`;

/** Why there is no weather, or only for a part. Empty if it is complete. */
export function describeMissing({ weather, availableFrom }) {
	if (availableFrom) {
		const day = formatDate(`${availableFrom}T00:00`);
		return weather === "TOO_EARLY" ? `Eine Wettervorhersage gibt es ab ${day}.` : `Für die letzten Tage gibt es eine Wettervorhersage ab ${day}.`;
	}
	return { UNAVAILABLE: "Das Wetter ist gerade nicht verfügbar.", INCOMPLETE: "Für einen Teil der Strecke fehlt gerade das Wetter." }[weather] ?? "";
}

/**
 * The section that tells what matters during the ride. `onShow` receives the hint that has been clicked and whether it is about
 * the weather, `onRetry` is called to load it again, and `typeOf` tells the type of a place by its id.
 */
export function setupRideAdvice({ onShow, onRetry, typeOf }) {
	const section = document.querySelector("#ride-advice");
	const list = section.querySelector("#ride-advice-list");
	const more = section.querySelector("#ride-advice-more");
	const note = section.querySelector("#ride-advice-note");
	const source = section.querySelector("#ride-advice-source");
	const status = section.querySelector("#ride-advice-status");
	const retry = section.querySelector("#ride-advice-retry");
	let advice = null;
	let expanded = false;
	let hasPlaceholders = false;

	function row(hint) {
		const item = element("li", "");
		const button = element("button", "ride-advice__hint");
		button.type = "button";
		button.innerHTML = ICONS[hint.kind];
		const text = element("span", "ride-advice__text");
		const title = `${hint.trend ? "Tendenz: " : ""}${titleOf(hint, hint.place && typeOf(hint.place.id))}`;
		const detail = detailOf(hint);
		text.append(element("strong", "ride-advice__title", title), element("span", "ride-advice__detail", detail));
		button.append(text, element("strong", "ride-advice__value", valueOf(hint)));
		button.title = `${title}, ${detail}`;
		button.addEventListener("click", () => onShow(hint, WEATHER.includes(hint.kind)));
		item.append(button);
		return item;
	}

	function render() {
		const shown = advice.hints.filter(({ visible }) => visible || expanded);
		const isTrip = advice.days.length > 1;
		let day = null;
		list.replaceChildren(...shown.flatMap((hint) => {
			const heading = [];
			if (isTrip && hint.day !== day) {
				day = hint.day;
				heading.push(element("li", "ride-advice__day", `Tag ${day}, ${formatDate(advice.days.find(({ number: n }) => n === day).start)}`));
			}
			return [...heading, row(hint)];
		}));
		const hidden = advice.hints.filter(({ visible }) => !visible).length;
		more.hidden = hidden === 0;
		more.setAttribute("aria-expanded", expanded);
		more.textContent = expanded ? "Weniger anzeigen" : `Mehr anzeigen (${hidden})`;
		const notes = [
			advice.quiet ? describeQuiet(advice.quiet) : "",
			!advice.quiet && advice.hints.length === 0 ? "Nichts zu Öffnungszeiten und Tageslicht." : "",
			describeMissing(advice),
		].filter(Boolean);
		note.textContent = notes.join(" ");
		note.hidden = notes.length === 0;
		retry.hidden = advice.weather !== "UNAVAILABLE";
		source.hidden = !advice.fetched;
		if (advice.fetched) {
			showSource(source, advice.fetched);
		}
	}

	/** As high as the hints usually are, so that nothing moves when they arrive. */
	function showPlaceholders() {
		hasPlaceholders = true;
		section.hidden = false;
		list.replaceChildren(...Array.from({ length: PLACEHOLDERS }, () => {
			const item = element("li", "ride-advice__hint ride-advice__hint--placeholder skeleton");
			item.setAttribute("aria-hidden", "true");
			const text = element("span", "ride-advice__text");
			text.append(element("span", "skeleton__bar skeleton__bar--name"), element("span", "skeleton__bar skeleton__bar--detail"));
			item.append(element("span", "skeleton__bar ride-advice__icon"), text, element("span", "skeleton__bar skeleton__bar--distance"));
			return item;
		}));
		for (const other of [more, note, source, retry]) {
			other.hidden = true;
		}
	}

	retry.addEventListener("click", onRetry);
	more.addEventListener("click", () => {
		expanded = !expanded;
		render();
	});

	return {
		element: section,
		/** Null hides the section. */
		show(newAdvice) {
			hasPlaceholders = false;
			advice = newAdvice;
			section.hidden = !advice;
			if (advice) {
				render();
			}
		},
		showError(message) {
			hasPlaceholders = false;
			advice = null;
			section.hidden = false;
			retry.hidden = false;
			list.replaceChildren();
			more.hidden = true;
			source.hidden = true;
			note.textContent = message;
			note.hidden = false;
		},
		/** While it takes long, "LONG" or "SLOW", otherwise null. What is visible stays until there is something new. */
		setWaiting(level) {
			section.classList.toggle("is-loading", Boolean(level && advice));
			if (level && !advice && !hasPlaceholders) {
				showPlaceholders();
			} else if (!level && hasPlaceholders) {
				hasPlaceholders = false;
				section.hidden = true;
			}
			status.textContent = level ? (level === "SLOW" ? SLOW_TEXT : "Hinweise werden geladen …") : "";
			// at first one sees it anyway
			status.classList.toggle("visually-hidden", level !== "SLOW");
		},
		collapse() {
			expanded = false;
		},
	};
}

