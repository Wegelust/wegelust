import { describeDays, isNight } from "./days.js";
import { formatAscent, formatDuration, formatKilometers, formatMeters } from "./format.js";
import { REMOVE_ICON, SWAP_ICON, UP_ICON, DOWN_ICON } from "./icons.js";
import { nameOf } from "./pois.js";

/** A day is not made shorter than this. */
const MIN_DAY = 5000;

function element(name, className, text = "") {
	const result = document.createElement(name);
	result.className = className;
	result.textContent = text;
	return result;
}

/** `key` identifies the button, to give the focus back when the list has been rendered again. */
function button(className, key, onClick, text = "") {
	const result = element("button", className, text);
	result.type = "button";
	result.dataset.key = key;
	result.addEventListener("click", onClick);
	return result;
}

function iconButton(icon, title, key, onClick) {
	const result = button("icon-button", key, onClick);
	result.innerHTML = icon;
	result.title = title;
	result.setAttribute("aria-label", title);
	return result;
}

/** How far the value is above the limit, or nothing. Less than one is not worth mentioning. */
function excess(value, limit, unit) {
	const above = Math.round(value / unit) - Math.round(limit / unit);
	return above > 0 ? ` (+${above.toLocaleString("de-DE")})` : "";
}

/** Between which distances from the start the night may be moved, without making a day shorter than possible. */
export const nightRange = (days, index) => [days[index].from + MIN_DAY, days[index + 1].to - MIN_DAY];

/**
 * The days of the planned trip in the panel. `onSelect` receives the index of a day or null, `onMoveNight` the index of the
 * waypoint and the new lodging, `onNights` the changed numbers of nights by the index of their waypoint, `onRemove` the
 * index of a waypoint, and `onHover` a place that would be the new lodging, or null.
 */
export function createTripDays(section, lodgings, { onSelect, onMoveNight, onNights, onRemove, onHover, onMark }) {
	const title = section.querySelector("#trip-days-title");
	const list = section.querySelector("#day-list");

	function figures(day, { limits, speed }) {
		const result = element("span", "day__detail");
		if (day.distanceMeters === undefined) {
			return result;
		}
		const tooHilly = limits ? excess(day.ascentMeters, limits.ascentMeters, 1) : "";
		result.append(element("span", tooHilly && "day__excess", formatAscent(day.ascentMeters) + tooHilly),
			speed > 0 ? `, ${formatDuration(day.distanceMeters / 1000 / speed)}` : "");
		return result;
	}

	function dayRow(day, model) {
		const { selected, limits } = model;
		const choose = button("day__choose", `day-${day.index}`, () => onSelect(day.index === selected ? null : day.index));
		choose.setAttribute("aria-expanded", day.index === selected);
		const tooLong = limits && day.distanceMeters !== undefined ? excess(day.distanceMeters, limits.distanceMeters, 1000) : "";
		const number = element("span", "day__number", String(day.number));
		number.setAttribute("aria-hidden", "true");
		choose.append(number, element("span", "day__name", `Tag ${day.number}`),
			element("span", `day__distance${tooLong ? " day__excess" : ""}`,
				day.distanceMeters === undefined ? "" : formatKilometers(day.distanceMeters) + tooLong),
			figures(day, model));
		return choose;
	}

	function adjustButton(day, days, night, direction, shorter) {
		const { last: waypoint, to: position } = days[night];
		const poi = lodgings.next(position, direction, ...nightRange(days, night));
		const text = shorter ? "‹ Kürzer" : "Länger ›";
		const result = button("day__adjust", shorter ? "shorter" : "longer", () => onMoveNight(waypoint, poi));
		result.append(element("strong", "", text));
		result.disabled = !poi;
		if (!poi) {
			const [first, last] = nightRange(days, night);
			const missing = lodgings.isIncomplete(direction > 0 ? position : first, direction > 0 ? last : position);
			result.append(element("span", "", lodgings.state() === "loading" ? "Suche läuft …"
				: missing ? "Keine Daten zu Orten" : "Keine Übernachtung"));
			return result;
		}
		const [from, to] = night === day.index ? [day.from, poi.distanceFromStart] : [poi.distanceFromStart, day.to];
		result.append(
			element("span", "", `etwa ${Math.round((to - from + poi.distanceToRoute) / 1000)} km, ${formatAscent(lodgings.ascentBetween(from, to))}`),
			element("span", "day__lodging-name", nameOf(poi)),
		);
		for (const event of ["mouseenter", "focus"]) {
			result.addEventListener(event, () => onHover(poi));
		}
		for (const event of ["mouseleave", "blur"]) {
			result.addEventListener(event, () => onHover(null));
		}
		return result;
	}

	/** Moves the night after the day, or the one before the last day. */
	function adjustment(day, { days, waypoints }) {
		const result = element("div", "day__adjustment");
		if (days.length < 2 || day.from === undefined) {
			return result;
		}
		const isLast = day.index === days.length - 1;
		const night = isLast ? day.index - 1 : day.index;
		if (lodgings.state() === "failed") {
			result.append(element("p", "hint", "Übernachtungen lassen sich gerade nicht suchen. Der Tag lässt sich trotzdem über den Pin auf der Karte ändern."));
		} else {
			const other = days[isLast ? night : night + 1];
			const buttons = element("div", "day__adjust-buttons");
			buttons.append(adjustButton(day, days, night, isLast ? 1 : -1, true), adjustButton(day, days, night, isLast ? -1 : 1, false));
			result.append(element("p", "hint", `Früher oder später übernachten, Tag ${other.number} gleicht aus`), buttons);
		}
		if (!isLast) {
			result.append(button("button button--quiet day__rest-button", "add-rest",
				() => onNights(new Map([[day.last, waypoints[day.last].nights + 1]])), `Ruhetag nach Tag ${day.number} einlegen`));
		}
		return result;
	}

	function lodgingRow(day, { waypoints, nameAt, iconAt, poiAt, marked }) {
		const index = day.last;
		const waypoint = waypoints[index];
		const row = element("li", "day__lodging");
		const symbol = element("span", "day__symbol", iconAt(index));
		symbol.setAttribute("aria-hidden", "true");
		const name = button("day__lodging-name", `lodging-${index}`, () => onMark(index), nameAt(index));
		name.dataset.markWaypoint = index;
		name.setAttribute("aria-pressed", waypoint === marked);
		const label = element("span", "day__lodging-label");
		label.append(name, day.nights > 1 ? `, ${day.nights} Nächte` : "");
		const alternative = lodgings.state() === "ready" ? lodgings.alternative(poiAt(index) ?? waypoint) : undefined;
		const detail = element("span", "day__detail");
		const actions = element("span", "day__actions");
		if (alternative) {
			const { poi, meters } = alternative;
			detail.textContent = `Alternative: ${nameOf(poi)}, ${meters < 1000 ? formatMeters(meters) : formatKilometers(meters)}`;
			actions.append(iconButton(SWAP_ICON, `Stattdessen in ${nameOf(poi)} übernachten`, `swap-${index}`, () => onMoveNight(index, poi)));
		} else if (lodgings.state() === "ready") {
			if (lodgings.isIncomplete(day.to, day.to)) {
				detail.textContent = "Keine Daten zu Orten in diesem Gebiet";
			} else {
				detail.textContent = "Keine Alternative im Umkreis von 5 km";
				detail.classList.add("day__excess");
			}
		}
		actions.append(iconButton(REMOVE_ICON, `${nameAt(index)} entfernen, die beiden Tage werden einer`, `remove-${index}`, () => onRemove(index)));
		row.append(symbol, label, actions, detail);
		return row;
	}

	/** One for each further night. */
	function restRows(day, { waypoints }) {
		const nights = waypoints.map((_, index) => index).filter((index) => isNight(waypoints, index));
		const position = nights.indexOf(day.last);
		const move = (to) => onNights(new Map([[day.last, waypoints[day.last].nights - 1], [to, waypoints[to].nights + 1]]));
		return Array.from({ length: day.nights - 1 }, (_, rest) => {
			const row = element("li", "day__rest");
			const number = day.number + rest + 1;
			const actions = element("span", "day__actions");
			const arrows = [[UP_ICON, "früher", nights[position - 1]], [DOWN_ICON, "später", nights[position + 1]]];
			for (const [icon, when, to] of arrows) {
				const arrow = iconButton(icon, `Ruhetag eine Übernachtung ${when}`, `rest-${when}-${day.last}-${rest}`, () => move(to));
				arrow.disabled = to === undefined;
				actions.append(arrow);
			}
			actions.append(iconButton(REMOVE_ICON, `Ruhetag an Tag ${number} entfernen`, `rest-remove-${day.last}-${rest}`,
				() => onNights(new Map([[day.last, waypoints[day.last].nights - 1]]))));
			row.append(element("span", "day__number day__number--rest", String(number)), element("span", "day__name", "Ruhetag"), actions);
			return row;
		});
	}

	return {
		/** `createStops` returns the list of the waypoints between the start and the end of a day. */
		render(model) {
			const { days, selected, createStops } = model;
			const focused = list.contains(document.activeElement) ? document.activeElement.dataset.key : null;
			title.textContent = describeDays(days);
			list.replaceChildren(...days.flatMap((day) => {
				const item = element("li", `day${day.index === selected ? " is-selected" : ""}`);
				item.style.setProperty("--day-color", day.color);
				item.style.setProperty("--day-text-color", day.textColor);
				item.append(dayRow(day, model));
				if (day.index === selected) {
					item.append(createStops(day), adjustment(day, model));
				}
				return day.nights > 0 ? [item, lodgingRow(day, model), ...restRows(day, model)] : [item];
			}));
			onHover(null);
			if (focused) {
				list.querySelector(`[data-key="${focused}"]`)?.focus({ preventScroll: true });
			}
		},
	};
}
