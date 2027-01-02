import { element } from "./dom.js";

const MINUTE = 60_000;

/** Times from the server have no zone, they are those of the clocks there. So they are only calculated with as if they were UTC. */
export const parseTime = (text) => Date.parse(`${text}Z`);

const clock = new Intl.DateTimeFormat("de-DE", { hour: "numeric", minute: "2-digit", timeZone: "UTC" });
const weekday = new Intl.DateTimeFormat("de-DE", { weekday: "short", timeZone: "UTC" });
const date = new Intl.DateTimeFormat("de-DE", { weekday: "short", day: "numeric", month: "long", timeZone: "UTC" });

const toNumber = (time) => (typeof time === "string" ? parseTime(time) : time);
/** For example "9:05". */
export const formatClock = (time) => clock.format(Math.round(toNumber(time) / MINUTE) * MINUTE).replace(/^0(?=\d)/, "");
/** For example "Sa". */
export const formatWeekday = (time) => weekday.format(toNumber(time));
/** For example "Sa., 12. Juni". */
export const formatDate = (time) => date.format(toNumber(time));
export const isSameDay = (a, b) => new Date(toNumber(a)).toISOString().slice(0, 10) === new Date(toNumber(b)).toISOString().slice(0, 10);

/** Arrival at a place: only the time, with the day if it is another one than that of the departure. */
export const formatArrival = (time, start) => (isSameDay(time, start) ? "" : `${formatWeekday(time)} `) + formatClock(time);

/** The element with the time of arrival in the row of a waypoint, which is filled later. */
export function createArrival() {
	return element("span", "stop__arrival");
}

/**
 * The row with the departure. What the user has entered is only known here, until another tour is opened. Otherwise there is a
 * suggestion of the server. `onChange` is called after an entry.
 */
export function setupDeparture(onChange) {
	const row = document.querySelector("#departure");
	const day = row.querySelector("#departure-date");
	const time = row.querySelector("#departure-time");
	const shortDay = row.querySelector("#departure-weekday");
	let entered = null;
	let shown = null;

	function show(departure) {
		shown = departure.slice(0, 16);
		// not while somebody types, a partly entered date is empty
		if (row.contains(document.activeElement) && !(day.value && time.value)) {
			return;
		}
		const [date, hour] = shown.split("T");
		if (day.value !== date) {
			day.value = date;
		}
		if (time.value !== hour) {
			time.value = hour;
		}
		shortDay.textContent = formatWeekday(shown);
	}

	row.addEventListener("change", () => {
		if (!day.value || !time.value) {
			return;
		}
		// other days cannot be chosen, but still typed
		if (day.max && day.value > day.max) {
			day.value = day.max;
		}
		entered = `${day.value}T${time.value.slice(0, 5)}`;
		shortDay.textContent = formatWeekday(entered);
		onChange();
	});
	row.addEventListener("focusout", ({ relatedTarget }) => {
		if (!row.contains(relatedTarget) && !(day.value && time.value)) {
			day.value = "";
			time.value = "";
			show(shown);
		}
	});

	show(row.dataset.departure);

	return {
		element: row,
		/** Null without an entry. */
		entered: () => entered,
		/** What the server has used, which is a suggestion if there is no entry or if that is over, and the `first` and `last` day to choose. */
		show(departure, isSuggested, { first, last }) {
			day.min = first;
			day.max = last ?? "";
			if (isSuggested) {
				entered = null;
			}
			show(departure);
		},
		forget() {
			entered = null;
		},
	};
}
