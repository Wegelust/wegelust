import { findNightMoves } from "./api.js";
import { cumulativeAscents } from "./days.js";
import { indexAt } from "./line.js";

/** The user may change something else right away. */
const WAIT_MILLIS = 600;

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

/** Knows where the nights of the planned trip can be moved to. `onChange` is called when that has changed. */
export function createTripLodgings(onChange) {
	/** What the user wants, or null for the usual. */
	let options = null;
	let route = null;
	let nights = [];
	let ascents = [];
	/** For each of the nights. */
	let moves = [];
	let state = "unknown";
	let search = null;
	let timer = null;

	async function load() {
		const current = new AbortController();
		search = current;
		try {
			const result = await findNightMoves({ coordinates: route.coordinates, lodging: options, nights }, current.signal);
			const byId = new Map(result.lodgings.map((poi) => [poi.id, poi]));
			moves = result.nights.map((night) => ({
				...night,
				earlier: byId.get(night.earlier),
				later: byId.get(night.later),
				alternative: byId.get(night.alternative),
				targets: night.targets.map(({ fromMeters, id }) => ({ fromMeters, poi: byId.get(id) })),
			}));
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

	/**
	 * Where the night at the waypoint can be moved to: the lodgings `earlier` and `later` and the `alternative` nearby, as far
	 * as there are any. Undefined if that is not known.
	 */
	const movesOf = ({ lon, lat }) => moves[nights.findIndex((night) => night.lon === lon && night.lat === lat)];

	return {
		/** The kinds of lodgings and how far they may be away from the route. Null for the usual ones. */
		setOptions(newOptions) {
			options = newOptions;
		},
		/**
		 * Null if there is no route, or none that belongs to a trip. The nights are in the order of the route, each with its
		 * position and `distanceFromStart`, and the `poiId` and `name` of its lodging.
		 */
		setRoute(newRoute, newNights) {
			if (newRoute?.coordinates === route?.coordinates && JSON.stringify(newNights) === JSON.stringify(nights)) {
				return;
			}
			route = newRoute;
			nights = newNights;
			clearTimeout(timer);
			search?.abort();
			moves = [];
			state = route ? "loading" : "unknown";
			ascents = route ? ascentsOf(route) : [];
			if (route) {
				timer = setTimeout(load, WAIT_MILLIS);
			}
		},
		state: () => state,
		movesOf,
		/** The lodging for the night at the waypoint if it is dragged to this distance from the start. Undefined if there is none. */
		target(waypoint, meters) {
			const targets = movesOf(waypoint)?.targets ?? [];
			return (targets.findLast(({ fromMeters }) => fromMeters <= meters) ?? targets[0])?.poi;
		},
		ascentBetween: (from, to) => ascents[indexAt(route.distances, to)] - ascents[indexAt(route.distances, from)],
	};
}
