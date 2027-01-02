import { SUGGESTION_COLORS, SUGGESTION_TEXT_COLORS } from "./colors.js";
import { cumulativeDistances, part } from "./line.js";
import { blendSlopes } from "./slopes.js";

/** Climbs smaller than this are treated as noise, as on the server. */
const ASCENT_THRESHOLD = 5;

/** They are repeated on long trips, but consecutive days always differ. */
export const dayColor = (index) => SUGGESTION_COLORS[index % SUGGESTION_COLORS.length];
export const dayTextColor = (index) => SUGGESTION_TEXT_COLORS[index % SUGGESTION_TEXT_COLORS.length];

/** Whether the trip stays overnight at the waypoint. At the start and the destination that is not part of it. */
export const isNight = (waypoints, index) => index > 0 && index < waypoints.length - 1 && waypoints[index].nights > 0;

/**
 * The days with riding. `number` also counts the days of rest, `first` and `last` are the indexes of the waypoints where the
 * day starts and ends. How long and hilly it is, is only known if the route belongs to the waypoints.
 */
export function daysOf(waypoints, route) {
	const known = route?.waypointDistances?.length === waypoints.length && route.legAscents?.length === waypoints.length - 1;
	const days = [];
	let number = 1;
	let first = 0;
	for (let last = 1; last < waypoints.length; last++) {
		const nights = isNight(waypoints, last) ? waypoints[last].nights : 0;
		if (nights > 0 || last === waypoints.length - 1) {
			const index = days.length;
			const [from, to] = known ? [route.waypointDistances[first], route.waypointDistances[last]] : [];
			days.push({
				index, number, first, last, nights, color: dayColor(index), textColor: dayTextColor(index),
				...(known && {
					from, to, distanceMeters: to - from,
					ascentMeters: route.legAscents.slice(first, last).reduce((sum, ascent) => sum + ascent, 0),
				}),
			});
			number += nights;
			first = last;
		}
	}
	return days;
}

/** The slopes between two distances from the start, as if the route started there. */
const slopesBetween = (slopes, from, to) => slopes
	.filter(({ fromMeters, toMeters }) => toMeters > from && fromMeters < to)
	.map((slope) => ({ ...slope, fromMeters: Math.max(slope.fromMeters, from) - from, toMeters: Math.min(slope.toMeters, to) - from }));

/** The route in parts for the map: each day in its color. A selected one shows its slopes instead, the others step back. */
export function dayParts(route, days, selected, metersPerPixel) {
	return days.flatMap(({ index, from, to, color }) => {
		const coordinates = part(route, from, to);
		if (index !== selected) {
			return [{ coordinates, color, faded: selected !== null }];
		}
		const slopes = slopesBetween(route.slopes ?? [], from, to);
		const parts = slopes.length > 0
			? blendSlopes({ coordinates, distances: cumulativeDistances(coordinates), slopes }, metersPerPixel)
			: [{ coordinates, slope: 0 }];
		return parts.map((slope) => ({ ...slope, outline: color }));
	});
}

/** The same with a single color, for the view of the weather. Without a selected day the days do not differ. */
export const plainParts = (route, days, selected) => days.map(({ index, from, to }) => ({
	coordinates: part(route, from, to), slope: 0, faded: selected !== null && index !== selected,
}));

/** Ascent from the start for every coordinate, calculated like on the server. */
export function cumulativeAscents(coordinates) {
	let ascent = 0;
	let low = null;
	let high = null;
	const climb = () => (high - low >= ASCENT_THRESHOLD ? high - low : 0);
	return coordinates.map(([, , elevation]) => {
		if (elevation === undefined) {
			return ascent;
		}
		if (low === null) {
			low = elevation;
			high = elevation;
		} else if (elevation > high) {
			high = elevation;
		} else if (high - elevation >= ASCENT_THRESHOLD) {
			ascent += climb();
			low = elevation;
			high = elevation;
		} else if (high - low < ASCENT_THRESHOLD && elevation < low) {
			low = elevation;
			high = elevation;
		}
		return ascent + climb();
	});
}

/** For example "6 Tage, davon 1 Ruhetag". */
export function describeDays(days) {
	const last = days.at(-1);
	const total = last ? last.number : 0;
	const rest = total - days.length;
	return `${total === 1 ? "1 Tag" : `${total} Tage`}${rest > 0 ? `, davon ${rest === 1 ? "1 Ruhetag" : `${rest} Ruhetage`}` : ""}`;
}
