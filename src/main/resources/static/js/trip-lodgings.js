import { findPois } from "./api.js";
import { cumulativeAscents } from "./days.js";
import { distance, indexAt } from "./line.js";
import { compareLodgings } from "./pois.js";

/** An alternative is at most this far away from the lodging, as on the server. */
const ALTERNATIVE_METERS = 5000;
/** The next lodging is at least this far away, otherwise a step would hardly change the day. */
const MIN_STEP = 5000;
/** Of the lodgings this close behind each other one that suits cyclists is offered, or else the one closest to the route. */
const SAME_TOWN = 2000;
/** The same lodging is sometimes mapped twice, as a building and as its entrance. */
const SAME_PLACE = 300;
/** The user may change something else right away. */
const WAIT_MILLIS = 600;
const DEFAULT_OPTIONS = { types: ["HOTEL", "GUEST_HOUSE", "HOSTEL", "CAMP_SITE"], maxDistanceMeters: 2000 };

/**
 * Ascent from the start for every coordinate. BRouter filters elevations in another way, so what is measured on the line
 * only tells how the ascent of a leg is spread.
 */
function ascentsOf({ coordinates, distances, waypointDistances, legAscents }) {
	const measured = cumulativeAscents(coordinates);
	const ends = waypointDistances.map((meters) => indexAt(distances, meters));
	const result = [0];
	let before = 0;
	legAscents.forEach((ascent, leg) => {
		const [from, to] = [ends[leg], ends[leg + 1]];
		const total = measured[to] - measured[from];
		for (let i = from + 1; i <= to; i++) {
			result[i] = before + ascent * (total > 0 ? (measured[i] - measured[from]) / total : (i - from) / (to - from));
		}
		before += ascent;
	});
	return result;
}

/** Knows the lodgings along the planned trip, to move its nights. `onChange` is called when that has changed. */
export function createTripLodgings(onChange) {
	let options = DEFAULT_OPTIONS;
	let route = null;
	let ascents = [];
	let lodgings = [];
	/** Parts of the route without any data about places. */
	let uncovered = [];
	let state = "unknown";
	let search = null;
	let timer = null;

	const place = ({ lon, lat }) => [lon, lat];
	const isSame = (a, b) => a.id === b.id
		|| (a.name && a.name.toLowerCase() === b.name?.toLowerCase() && distance(place(a), place(b)) < SAME_PLACE);

	const nearby = (lodging) => lodgings.filter((other) => !isSame(other, lodging)
		&& distance(place(other), place(lodging)) <= ALTERNATIVE_METERS);

	/** Those where a night may be moved to: close to the route, and with an alternative. */
	const suitable = (from, to) => lodgings.filter((poi) => poi.distanceToRoute <= options.maxDistanceMeters
		&& poi.distanceFromStart >= from && poi.distanceFromStart <= to && nearby(poi).length > 0);

	const best = (pois) => pois.toSorted(compareLodgings(({ distanceToRoute }) => distanceToRoute))[0];

	async function load() {
		const current = new AbortController();
		search = current;
		try {
			const { pois, uncovered: parts } = await findPois({
				coordinates: route.coordinates, types: options.types, maxDistanceMeters: ALTERNATIVE_METERS,
			}, current.signal);
			lodgings = pois.toSorted((a, b) => a.distanceFromStart - b.distanceFromStart);
			uncovered = parts;
			state = "ready";
		} catch (error) {
			if (error.name === "AbortError") {
				return;
			}
			state = "failed";
		}
		if (!current.signal.aborted) {
			onChange();
		}
	}

	return {
		/** The kinds of lodgings and how far they may be away from the route. Null for the usual ones. */
		setOptions(newOptions) {
			options = newOptions ?? DEFAULT_OPTIONS;
		},
		/** Null if there is none, or none that belongs to a trip. */
		setRoute(newRoute) {
			if (newRoute?.coordinates === route?.coordinates) {
				return;
			}
			route = newRoute;
			clearTimeout(timer);
			search?.abort();
			lodgings = [];
			uncovered = [];
			state = route ? "loading" : "unknown";
			ascents = route ? ascentsOf(route) : [];
			if (route) {
				timer = setTimeout(load, WAIT_MILLIS);
			}
		},
		state: () => state,
		/** Whether data about places is missing somewhere between two distances from the start. */
		isIncomplete: (from, to) => uncovered.some((part) => part.from <= to && part.to >= from),
		/** The best other lodging nearby as `poi`, with the distance in `meters`. Undefined if there is none. */
		alternative(lodging) {
			const metersTo = (poi) => distance(place(poi), place(lodging));
			const [poi] = nearby(lodging).sort(compareLodgings(metersTo));
			return poi && { poi, meters: metersTo(poi) };
		},
		/** The next lodging in the direction, 1 or -1, between two distances from the start. Undefined if there is none. */
		next(position, direction, from, to) {
			const candidates = direction > 0 ? suitable(Math.max(from, position + MIN_STEP), to)
				: suitable(from, Math.min(to, position - MIN_STEP)).reverse();
			const [first] = candidates;
			return first && best(candidates.filter((poi) =>
				Math.abs(poi.distanceFromStart - first.distanceFromStart) < SAME_TOWN));
		},
		/**
		 * The lodging closest to the position, or one in the same town that suits cyclists, between two distances from the start.
		 * Undefined if there is none.
		 */
		nearest(position, from, to) {
			const away = (poi) => Math.abs(poi.distanceFromStart - position);
			const candidates = suitable(from, to).toSorted((a, b) => away(a) - away(b));
			const [first] = candidates;
			return candidates.filter((poi) => Math.abs(poi.distanceFromStart - first.distanceFromStart) < SAME_TOWN)
				.sort(compareLodgings(away))[0];
		},
		ascentBetween: (from, to) => ascents[indexAt(route.distances, to)] - ascents[indexAt(route.distances, from)],
	};
}
