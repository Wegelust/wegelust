import { element } from "./dom.js";
import { formatKilometers, formatMeters } from "./format.js";
import { part } from "./line.js";

/** The names of the surfaces. Their colors are in the styles. */
const NAMES = {
	ASPHALT: "Asphalt", PAVING_STONES: "Pflaster", COBBLESTONE: "Kopfsteinpflaster", FINE_GRAVEL: "Feiner Schotter",
	COARSE_GRAVEL: "Grober Schotter", SOIL: "Naturboden", GRASS: "Gras", SAND: "Sand", UNKNOWN: "Unbekannt",
};

/** Those of the trails, "NONE" are all other ways. */
const TRAIL_NAMES = {
	S0: "S0", S1: "S1", S2: "S2", S3: "S3", S4: "S4", S5: "S5", S6: "S6", UNKNOWN: "Pfad ohne Angabe", NONE: "Kein Trail",
};

/** The name of the section at a distance from the start, or null if there are none. */
function nameAt(sections, property, names, meters) {
	const section = sections.find(({ toMeters }) => meters <= toMeters) ?? sections.at(-1);
	return section ? names[section[property]] : null;
}

/** The surface at a distance from the start, or null if those of the route are not known. */
export const surfaceNameAt = (surfaces, meters) => nameAt(surfaces, "surface", NAMES, meters);

/** The difficulty of the trail at a distance from the start, or null if there is none. */
export const trailNameAt = (trails, meters) =>
	(trails.find(({ toMeters }) => meters <= toMeters)?.trail === "NONE" ? null : nameAt(trails, "trail", TRAIL_NAMES, meters));

/** The surfaces of a route, or an empty list if there is nothing to tell about them. */
export const knownSurfaces = (route) =>
	(route?.surfaces?.some(({ surface }) => surface !== "UNKNOWN") ? route.surfaces : []);

/** The sections of a route with the same difficulty, or an empty list if it uses no trails. */
export function trailsOf(route) {
	const trails = [];
	for (const { trail = "NONE", fromMeters, toMeters } of route?.surfaces ?? []) {
		if (trails.at(-1)?.trail === trail) {
			trails.at(-1).toMeters = toMeters;
		} else {
			trails.push({ trail, fromMeters, toMeters });
		}
	}
	return trails.some(({ trail }) => trail !== "NONE") ? trails : [];
}

const UNPAVED = ["FINE_GRAVEL", "COARSE_GRAVEL", "SOIL", "GRASS", "SAND"];

/** Less than this is hardly noticed, for example the way across a yard. */
export const MIN_UNPAVED = 100;

/** How much of the route is known to be unpaved. */
export const unpavedMeters = (route) => (route.surfaces ?? []).filter(({ surface }) => UNPAVED.includes(surface))
	.reduce((sum, { fromMeters, toMeters }) => sum + toMeters - fromMeters, 0);

const linesOf = (route, sections) => sections.map(({ fromMeters, toMeters }) => part(route, fromMeters, toMeters));

/** The lines of all sections with this surface, none if it is null. */
export const sectionsWith = (route, surface) => linesOf(route, knownSurfaces(route).filter((section) => section.surface === surface));

/** The lines of all trails with this difficulty, none if it is null. */
export const trailsWith = (route, trail) => linesOf(route, (route?.trails ?? []).filter((section) => section.trail === trail));

/** Another surface than the longest one is only worth mentioning from this share on. */
const MIN_SECOND_SHARE = 0.1;

/** How long the route is on each kind of way. */
function sumUp(sections, property) {
	const meters = new Map();
	sections.forEach(({ [property]: value, fromMeters, toMeters }) => meters.set(value, (meters.get(value) ?? 0) + toMeters - fromMeters));
	return [...meters].map(([value, length]) => ({ value, length }));
}

function formatShare(share) {
	const percent = Math.round(share * 100);
	return percent < 1 ? "< 1 %" : `${percent} %`;
}

const formatLength = (length) => (length < 1000 ? formatMeters(length) : formatKilometers(length));

/** The longest surface, and the second one if there is much of it. */
function shorten(sums, total) {
	return sums.filter(({ value }) => value !== "UNKNOWN").slice(0, 2)
		.filter(({ length }, index) => index === 0 || length / total >= MIN_SECOND_SHARE)
		.map(({ value, length }) => element("span", "surfaces__main", `${formatShare(length / total)} ${NAMES[value]}`));
}

/** The longest surface comes first, the unknown rest last. */
const sumUpSurfaces = (surfaces) => sumUp(surfaces, "surface")
	.sort((a, b) => (a.value === "UNKNOWN") - (b.value === "UNKNOWN") || b.length - a.length);

/** The surfaces along a route as a band, with the main ones as text for screen readers. Empty if they are not known. */
export function createSurfacesPreview(route) {
	const surfaces = knownSurfaces(route);
	if (surfaces.length === 0) {
		return [];
	}
	const band = element("span", "suggestions__surfaces");
	band.setAttribute("aria-hidden", "true");
	for (const { surface, fromMeters, toMeters } of surfaces) {
		const section = element("span", "suggestions__surface");
		section.dataset.surface = surface;
		section.style.flexGrow = toMeters - fromMeters;
		band.append(section);
	}
	const main = element("span", "visually-hidden");
	main.append(...shorten(sumUpSurfaces(surfaces), surfaces.at(-1).toMeters));
	return [band, main];
}

/** Replaces the bar and the list in the container. `onHover` receives the value below the pointer, or null. */
function showSums(container, property, names, sums, onHover) {
	const total = sums.reduce((sum, { length }) => sum + length, 0);
	const bar = element("div", "surfaces__bar");
	bar.setAttribute("aria-hidden", "true");
	const list = element("ul", "surfaces__list");
	for (const { value, length } of sums) {
		const share = element("span", "surfaces__part");
		share.dataset[property] = value;
		share.style.flexGrow = length;
		const item = element("li", "surfaces__item");
		item.dataset[property] = value;
		item.append(
			element("span", "surfaces__key"),
			element("span", "surfaces__name", names[value]),
			element("span", "surfaces__length", formatLength(length)),
			element("span", "surfaces__share", formatShare(length / total)),
		);
		for (const target of [share, item]) {
			target.addEventListener("pointerenter", () => onHover(value));
			target.addEventListener("pointerleave", () => onHover(null));
		}
		bar.append(share);
		list.append(item);
	}
	container.querySelectorAll(".surfaces__bar, .surfaces__list").forEach((old) => old.remove());
	if (sums.length > 0) {
		container.append(bar, list);
	}
	return total;
}

/**
 * Lists the surfaces of a route in the container, which is hidden if they are not known. It may have
 * an element for the main ones, to show them while the list is closed. `onHover` receives the surface
 * below the pointer, or null.
 */
export function showSurfaces(container, route, onHover) {
	// the row below the pointer disappears without an event
	onHover(null);
	const surfaces = knownSurfaces(route);
	// those of an imported tour are found some time after the import
	const pending = container.querySelector("[data-surfaces-pending]");
	const isPending = Boolean(pending && route && route.surfaces === null);
	if (pending) {
		pending.hidden = !isPending;
	}
	container.hidden = surfaces.length === 0 && !isPending;
	const sums = sumUpSurfaces(surfaces);
	const total = showSums(container, "surface", NAMES, sums, onHover);
	container.querySelector(".surfaces__short")?.replaceChildren(...(isPending ? ["wird noch ermittelt"] : shorten(sums, total)));
}

/** The longest one of the hardest sections, or null if the difficulty of all trails is unknown. */
function hardest(trails) {
	return trails.filter(({ trail }) => /^S\d$/.test(trail)).reduce((best, section) => {
		const order = best ? section.trail.localeCompare(best.trail) : 1;
		const longer = best && section.toMeters - section.fromMeters > best.toMeters - best.fromMeters;
		return order > 0 || (order === 0 && longer) ? section : best;
	}, null);
}

/**
 * Lists how difficult the `trails` of a route are, like its surfaces. The container is hidden if there are none.
 * It has an element for the hardest section.
 */
export function showTrails(container, route, onHover) {
	onHover(null);
	const trails = route?.trails ?? [];
	container.hidden = trails.length === 0;
	const order = Object.keys(TRAIL_NAMES);
	showSums(container, "trail", TRAIL_NAMES,
		sumUp(trails, "trail").sort((a, b) => order.indexOf(a.value) - order.indexOf(b.value)), onHover);
	const section = hardest(trails);
	container.querySelector(".surfaces__hardest").textContent = section
		? `max. ${section.trail} auf ${formatLength(section.toMeters - section.fromMeters)}` : "Schwierigkeit unbekannt";
}

/**
 * What the ways of a result are made of and how difficult its `trails` are, only visible while it is selected. `onHoverSurface`
 * and `onHoverTrail` receive what is below the pointer, or null.
 */
export function createWays(route, onHoverSurface, onHoverTrail) {
	const surfaces = element("section", "surfaces surfaces--compact suggestions__ways");
	surfaces.append(element("h3", "surfaces__title", "Untergrund"));
	showSurfaces(surfaces, route, onHoverSurface);
	const trails = element("section", "surfaces surfaces--compact suggestions__ways");
	const title = element("h3", "surfaces__title", "Trails ");
	title.append(element("span", "hint surfaces__hardest"));
	trails.append(title);
	showTrails(trails, route, onHoverTrail);
	return [surfaces, trails];
}
