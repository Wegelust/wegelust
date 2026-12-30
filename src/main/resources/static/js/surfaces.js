import { formatKilometers, formatMeters } from "./format.js";
import { part } from "./line.js";

/** The names of the surfaces. Their colors are in the styles. */
const NAMES = {
	ASPHALT: "Asphalt", PAVING_STONES: "Pflaster", COBBLESTONE: "Kopfsteinpflaster", FINE_GRAVEL: "Feiner Schotter",
	COARSE_GRAVEL: "Grober Schotter", SOIL: "Naturboden", GRASS: "Gras", SAND: "Sand", UNKNOWN: "Unbekannt",
};

/** The surface at a distance from the start, or null if those of the route are not known. */
export function surfaceNameAt(surfaces, meters) {
	const section = surfaces.find(({ toMeters }) => meters <= toMeters) ?? surfaces.at(-1);
	return section ? NAMES[section.surface] : null;
}

/** The surfaces of a route, or an empty list if there is nothing to tell about them. */
export const knownSurfaces = (route) =>
	(route?.surfaces?.some(({ surface }) => surface !== "UNKNOWN") ? route.surfaces : []);

/** The lines of all sections with this surface, none if it is null. */
export const sectionsWith = (route, surface) => knownSurfaces(route).filter((section) => section.surface === surface)
	.map(({ fromMeters, toMeters }) => part(route, fromMeters, toMeters));

/** Another surface than the longest one is only worth mentioning from this share on. */
const MIN_SECOND_SHARE = 0.1;

/** How long the route is on each surface. The longest one comes first, the unknown rest last. */
function sumUp(surfaces) {
	const meters = new Map();
	surfaces.forEach(({ surface, fromMeters, toMeters }) => meters.set(surface, (meters.get(surface) ?? 0) + toMeters - fromMeters));
	return [...meters].map(([surface, length]) => ({ surface, length }))
		.sort((a, b) => (a.surface === "UNKNOWN") - (b.surface === "UNKNOWN") || b.length - a.length);
}

function formatShare(share) {
	const percent = Math.round(share * 100);
	return percent < 1 ? "< 1 %" : `${percent} %`;
}

function element(name, className, text = "") {
	const created = document.createElement(name);
	created.className = className;
	created.textContent = text;
	return created;
}

/** The longest surface, and the second one if there is much of it. */
function shorten(sums, total) {
	return sums.filter(({ surface }) => surface !== "UNKNOWN").slice(0, 2)
		.filter(({ length }, index) => index === 0 || length / total >= MIN_SECOND_SHARE)
		.map(({ surface, length }) => element("span", "surfaces__main", `${formatShare(length / total)} ${NAMES[surface]}`));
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
	const sums = sumUp(surfaces);
	const total = sums.reduce((sum, { length }) => sum + length, 0);
	const bar = element("div", "surfaces__bar");
	bar.setAttribute("aria-hidden", "true");
	const list = element("ul", "surfaces__list");
	for (const { surface, length } of sums) {
		const share = element("span", "surfaces__part");
		share.dataset.surface = surface;
		share.style.flexGrow = length;
		const item = element("li", "surfaces__item");
		item.dataset.surface = surface;
		item.append(
			element("span", "surfaces__key"),
			element("span", "surfaces__name", NAMES[surface]),
			element("span", "surfaces__length", length < 1000 ? formatMeters(length) : formatKilometers(length)),
			element("span", "surfaces__share", formatShare(length / total)),
		);
		for (const target of [share, item]) {
			target.addEventListener("pointerenter", () => onHover(surface));
			target.addEventListener("pointerleave", () => onHover(null));
		}
		bar.append(share);
		list.append(item);
	}
	container.querySelectorAll(".surfaces__bar, .surfaces__list").forEach((old) => old.remove());
	if (surfaces.length > 0) {
		container.append(bar, list);
	}
	container.querySelector(".surfaces__short")?.replaceChildren(...(isPending ? ["wird noch ermittelt"] : shorten(sums, total)));
}
