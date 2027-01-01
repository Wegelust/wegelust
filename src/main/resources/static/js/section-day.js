import { daysOf, describeDays, isNight } from "./days.js";
import { element } from "./dom.js";
import { formatAscent } from "./format.js";
import { part } from "./line.js";
import { excess } from "./trip-days.js";

/** A section that ends this close to a night ends there, because it can not be selected more precisely on a long trip. */
const SAME_NIGHT = 1000;
/** A day is not made shorter than this. */
const MIN_DAY = 5000;
/** A waypoint without a name this close to a new night becomes that, as on the server. */
const SAME_PLACE = 200;
const MAX_NIGHTS = 30;
/** Less is not worth telling, in meters. */
const SAME_LENGTH = 1000;

/**
 * Makes a day of a section. Its ends become nights, exactly there, and nights on the section move to them or are left out.
 * The others stay where they are. With `isMoving` the trip keeps its number of days if possible instead: if there are not
 * enough nights on the section, those before and after it move to its ends. Days of rest move with their night.
 *
 * The result has the new `waypoints`, where they are on the current route as `distances`, and the indexes of the previous
 * waypoints that are `removed`. It is null if the section is too short, and nothing is `changed` if it already is a day.
 */
export function makeDay(waypoints, route, section, isMoving = false) {
	const { waypointDistances } = route;
	const total = waypointDistances.at(-1);
	// nobody wants a day of some kilometers before or after it
	const from = section.from < MIN_DAY ? 0 : section.from;
	const to = total - section.to < MIN_DAY ? total : section.to;
	if (to - from < MIN_DAY) {
		return null;
	}
	const nights = waypoints.map(({ nights: count }, index) => ({ index, meters: waypointDistances[index], rest: count - 1 }))
		.filter(({ index }) => isNight(waypoints, index));
	const ends = [from, to].map((meters) => ({
		meters, isFixed: meters === 0 || meters === total, rest: 0,
		kept: nights.filter((night) => Math.abs(night.meters - meters) <= SAME_NIGHT)
			.toSorted((a, b) => Math.abs(a.meters - meters) - Math.abs(b.meters - meters))[0],
	}));
	const [start, end] = ends;
	const isOpen = ({ isFixed, kept }) => !isFixed && !kept;
	const open = ends.filter(isOpen);
	const others = nights.filter((night) => night !== start.kept && night !== end.kept);
	const first = from - (isOpen(start) ? MIN_DAY : 0);
	const last = to + (isOpen(end) ? MIN_DAY : 0);
	const inside = others.filter(({ meters }) => meters >= first && meters <= last);
	const before = isOpen(start) ? others.findLast(({ meters }) => meters < first) : undefined;
	const after = isOpen(end) ? others.find(({ meters }) => meters > last) : undefined;
	const gap = (night) => (night === before ? from - night.meters : night.meters - to);
	const outside = !isMoving ? [] : [before, after].filter(Boolean).sort((a, b) => gap(a) - gap(b))
		.slice(0, Math.max(0, open.length - inside.length));
	const moved = [...inside, ...outside].sort((a, b) => a.meters - b.meters);

	moved.forEach((night, position) => {
		const toStart = isOpen(start) && position === 0 && (night === before || moved.length >= open.length);
		(toStart || end.isFixed ? start : end).rest += night.rest;
	});
	const removed = moved.map(({ index }) => index);
	const withRest = (waypoint, count, rest) => ({ ...waypoint, nights: Math.min(count + rest, MAX_NIGHTS) });
	const stops = waypoints.map((waypoint, index) => {
		const { rest = 0 } = ends.find(({ kept }) => kept?.index === index) ?? {};
		return { waypoint: rest > 0 ? withRest(waypoint, waypoint.nights, rest) : waypoint, meters: waypointDistances[index] };
	}).filter((_, index) => !removed.includes(index));
	for (const { meters, rest } of open) {
		const [lon, lat] = part(route, meters, meters)[0];
		const next = stops.findIndex((stop, index) => index > 0 && stop.meters > meters);
		const index = next === -1 ? stops.length - 1 : next;
		const isReplaced = (at) => at > 0 && at < stops.length - 1 && Math.abs(stops[at].meters - meters) <= SAME_PLACE
			&& !stops[at].waypoint.label && !stops[at].waypoint.poiId && !stops[at].waypoint.nights;
		const replaced = [index - 1, index].find(isReplaced);
		stops.splice(replaced ?? index, replaced === undefined ? 0 : 1,
			{ waypoint: withRest({ lon, lat, label: null, poiId: null }, 1, rest), meters });
	}
	return {
		from, to, removed, changed: open.length > 0 || removed.length > 0,
		waypoints: stops.map(({ waypoint }) => waypoint), distances: stops.map(({ meters }) => meters),
	};
}

/**
 * The form above the selected section of a trip, which tells what happens to the days if the section becomes one of them.
 * Whether the nights next to it move can be chosen, if that makes a difference.
 * `onApply` receives the changed waypoints and the index of the new day.
 */
export function createSectionDay({ onApply }) {
	const form = document.querySelector("#section-day-form");
	const preview = document.querySelector("#section-day-preview");
	const button = form.querySelector("[type=submit]");
	const choice = document.querySelector("#section-day-choice");
	/** What can be chosen, each with its `value`, its `box` in the preview, the `waypoints` and the `index` of the new day. */
	let variants = [];

	const chosen = () => variants.find(({ value }) => value === form.elements["section-day"].value) ?? variants[0];

	function dayLine({ number, distanceMeters, ascentMeters }, limits, tag) {
		const line = element(tag, "section-day__line");
		const [tooLong, tooHilly] = limits
			? [excess(distanceMeters, limits.distanceMeters, 1000), excess(ascentMeters, limits.ascentMeters, 1)] : ["", ""];
		line.append(`Tag ${number}: etwa `,
			element("span", tooLong && "day__excess", `${Math.round(distanceMeters / 1000).toLocaleString("de-DE")} km${tooLong}`), ", ",
			element("span", tooHilly && "day__excess", `${formatAscent(ascentMeters)}${tooHilly}`));
		return line;
	}

	/** The lines that tell what changes, and the index of the new day. */
	function describe(made, { waypoints, route, limits, ascentBetween, nameAt }) {
		const { distances, removed } = made;
		const previous = daysOf(waypoints, route);
		const days = daysOf(made.waypoints, {
			waypointDistances: distances, legAscents: distances.slice(1).map((meters, index) => ascentBetween(distances[index], meters)),
		});
		const middle = (made.from + made.to) / 2;
		const index = days.findIndex(({ to }) => to > middle);
		const isNew = (day) => day && !previous.some(({ from, to }) =>
			Math.abs(from - day.from) < SAME_LENGTH && Math.abs(to - day.to) < SAME_LENGTH);
		const lodgings = removed.filter((at) => waypoints[at].poiId || waypoints[at].label).map(nameAt);
		const [count, previousCount] = [days, previous].map(describeDays);
		return {
			index,
			lines: [
				...[days[index - 1], days[index], days[index + 1]].filter((day) => day === days[index] || isNew(day))
					.map((day) => dayLine(day, limits, day === days[index] ? "strong" : "p")),
				...(count === previousCount ? [] : [element("p", "", `Insgesamt ${count} statt ${previousCount}`)]),
				...(lodgings.length === 0 ? [] : [element("p", "", `Entfällt: ${lodgings.join(", ")}`)]),
			],
		};
	}

	function createVariant(value, made, hint, plan) {
		const box = element("div", "section-day__variant");
		if (hint) {
			box.append(element("p", "hint", hint));
		}
		if (!made?.changed) {
			box.append(element("p", "", made ? "Dieser Abschnitt ist schon ein Tag." : `Ein Tag ist mindestens ${MIN_DAY / 1000} km lang.`));
			return { value, box, waypoints: null };
		}
		const { index, lines } = describe(made, plan);
		box.append(...lines);
		return { value, box, waypoints: made.waypoints, index };
	}

	/** The others stay invisible in the same place, so that the form keeps its height. */
	function showChosen() {
		const current = chosen();
		variants.forEach((variant) => variant.box.classList.toggle("section-day__variant--hidden", variant !== current));
		button.disabled = !current.waypoints;
	}

	choice.addEventListener("change", showChosen);
	form.addEventListener("submit", (event) => {
		event.preventDefault();
		const { waypoints, index } = chosen();
		if (waypoints) {
			onApply(waypoints, index);
		}
	});

	return {
		/**
		 * Shows the form for the `section` of a `route` through `waypoints`, with the `limits` of each day or null.
		 * `ascentBetween` tells the ascent between two distances from the start, and `nameAt` the name of a
		 * waypoint.
		 */
		show(plan) {
			const { waypoints, route, section } = plan;
			const [added, moved] = [false, true].map((isMoving) => makeDay(waypoints, route, section, isMoving));
			const hasChoice = JSON.stringify(added?.waypoints) !== JSON.stringify(moved?.waypoints);
			variants = !hasChoice ? [createVariant("ADD", added, null, plan)] : [
				createVariant("ADD", added, "Andere Nächte bleiben, wo sie sind", plan),
				createVariant("MOVE", moved, "Die Anzahl der Tage bleibt möglichst gleich", plan),
			];
			choice.hidden = !hasChoice;
			form.elements["section-day"].value = "ADD";
			preview.replaceChildren(...variants.map(({ box }) => box));
			showChosen();
		},
	};
}
