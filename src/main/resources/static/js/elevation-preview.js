import { element } from "./dom.js";

/** The size of the drawing, it is stretched to the available space. */
const WIDTH = 300;
const HEIGHT = 32;
/** Icons closer to each other than this part of the width would cover each other. */
const MIN_ICON_DISTANCE = 0.06;
/** Flat round trips should look flat, in meters. */
const MIN_RANGE = 50;

const elevationsOf = ({ coordinates }) => coordinates.map(([, , elevation]) => elevation);
const lowest = (elevations) => elevations.reduce((a, b) => Math.min(a, b), Infinity);
const highest = (elevations) => elevations.reduce((a, b) => Math.max(a, b), -Infinity);

/** The meters that all previews have to show, so that the routes can be compared. */
export const commonRange = (routes) => highest([MIN_RANGE, ...routes.map(elevationsOf)
	.filter((elevations) => !elevations.includes(undefined))
	.map((elevations) => highest(elevations) - lowest(elevations))]);

/** Marks a place with its icon above the elevation. Where there is no space for the icon only the line remains. */
function createMark({ icon, title }, position, hasSpace) {
	const mark = element("span", "suggestions__mark");
	mark.style.left = `${(position * 100).toFixed(2)}%`;
	mark.title = title;
	if (hasSpace) {
		mark.append(element("span", "suggestions__icon", icon));
	}
	return mark;
}

/**
 * A small picture of the elevation along a route, which is as high as `range` in meters. Null if the route has no elevation.
 * The places have an `icon`, a `title` and their `distanceFromStart`, by which they are sorted.
 */
export function createElevationPreview(route, range, places = []) {
	const elevations = elevationsOf(route);
	const total = route.distances.at(-1);
	if (!total || elevations.includes(undefined)) {
		return null;
	}
	const low = lowest(elevations);
	// more points are not visible
	const every = Math.max(1, Math.floor(elevations.length / WIDTH));
	const points = [];
	elevations.forEach((elevation, index) => {
		if (index % every === 0 || index === elevations.length - 1) {
			const x = (route.distances[index] / total) * WIDTH;
			// the line must not be cut off at the edges
			const y = HEIGHT - 1 - ((elevation - low) / range) * (HEIGHT - 2);
			points.push(`${x.toFixed(1)},${y.toFixed(1)}`);
		}
	});
	const line = `M${points.join("L")}`;
	const preview = element("span", "suggestions__elevation");
	preview.setAttribute("aria-hidden", "true");
	preview.innerHTML = `<svg viewBox="0 0 ${WIDTH} ${HEIGHT}" preserveAspectRatio="none">
		<path class="suggestions__area" d="${line}L${WIDTH},${HEIGHT}L0,${HEIGHT}Z"/>
		<path class="suggestions__line" d="${line}"/>
	</svg>`;
	preview.classList.toggle("suggestions__elevation--marked", places.length > 0);
	let previous = -Infinity;
	for (const place of places) {
		const position = Math.min(place.distanceFromStart / total, 1);
		const hasSpace = position - previous >= MIN_ICON_DISTANCE;
		if (hasSpace) {
			previous = position;
		}
		preview.append(createMark(place, position, hasSpace));
	}
	return preview;
}
