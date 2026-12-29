import { distance } from "./line.js";

/** A label is hidden if its line is shorter than this on the screen, in pixels. */
const MIN_LENGTH = 70;

/** The coordinate halfway along the line. */
function middle(coordinates) {
	const lengths = [0];
	for (let i = 1; i < coordinates.length; i++) {
		lengths.push(lengths[i - 1] + distance(coordinates[i - 1], coordinates[i]));
	}
	return coordinates[lengths.findIndex((length) => length >= lengths.at(-1) / 2)].slice(0, 2);
}

/** Names lines on the map, with a text next to the middle of each of them. */
export function createLineLabels(routeMap) {
	const { map } = routeMap;
	let labels = [];

	function place() {
		const visible = labels.filter(({ marker, line: { coordinates } }) => {
			const points = coordinates.filter((_, index) => index % Math.ceil(coordinates.length / 50) === 0 || index === coordinates.length - 1)
				.map(([lon, lat]) => map.project([lon, lat]));
			const [xs, ys] = [points.map(({ x }) => x), points.map(({ y }) => y)];
			const hidden = Math.hypot(Math.max(...xs) - Math.min(...xs), Math.max(...ys) - Math.min(...ys)) < MIN_LENGTH;
			marker.getElement().hidden = hidden;
			return !hidden;
		});
		if (visible.length > 0) {
			routeMap.placeBesidePins(visible.map(({ marker }) => marker), [], labels.map(({ line }) => line.simplified));
		}
	}

	map.on("moveend", place);

	return {
		/** Replaces all labels. Each line has its coordinates, a text, a color, and whether it is `strong`. A click is passed to `onClick`. */
		show(lines) {
			labels.forEach(({ marker }) => marker.remove());
			labels = lines.filter(({ coordinates }) => coordinates.length > 1).map((line) => {
				const element = document.createElement(line.onClick ? "button" : "div");
				element.className = `line-label${line.strong ? " line-label--strong" : ""}`;
				element.textContent = line.text;
				element.style.setProperty("--line-color", line.color);
				if (line.textColor) {
					element.style.setProperty("--line-text-color", line.textColor);
				}
				if (line.onClick) {
					element.type = "button";
					// the list can be used with the keyboard
					element.tabIndex = -1;
					element.addEventListener("click", (event) => {
						event.stopPropagation();
						line.onClick();
					});
				}
				// every tenth point is enough to see where the lines are
				const simplified = line.coordinates.filter((_, index) => index % 10 === 0);
				return { line: { ...line, simplified }, marker: routeMap.addMarker(element, middle(line.coordinates)) };
			});
			place();
		},
	};
}
