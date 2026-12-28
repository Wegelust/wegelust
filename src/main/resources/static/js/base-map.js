import { CONTOUR_MINZOOM } from "./route-map.js";

const BASE_MAP_KEY = "radtour.base-map";
const LAYERS_OPEN_KEY = "radtour.layers-open";
const LAYERS = [
	{ name: "cycleRoutes", toggle: "#cycle-routes-toggle", key: "radtour.cycle-routes" },
	{ name: "hillshading", toggle: "#hillshading-toggle", key: "radtour.hillshading" },
	{ name: "contours", toggle: "#contours-toggle", key: "radtour.contours" },
];

/** Lets the user choose the map and the layers on top of it. The choice is remembered. */
export function setupBaseMap(routeMap) {
	const choices = document.querySelector("#base-map");
	const options = [...choices.querySelectorAll("input")];
	const contours = document.querySelector("#contours-toggle");
	const contoursNote = document.querySelector("#contours-note");
	const layers = LAYERS.map(({ toggle, ...layer }) => ({ ...layer, toggle: document.querySelector(toggle) }));

	/** Without it, nothing would seem to happen when the contour lines are switched on. */
	function updateContoursNote() {
		contoursNote.hidden = !contours.checked || routeMap.map.getZoom() >= CONTOUR_MINZOOM;
	}

	function update() {
		updateContoursNote();
		const { value } = options.find(({ checked }) => checked);
		localStorage.setItem(BASE_MAP_KEY, value);
		layers.forEach(({ key, toggle }) => localStorage.setItem(key, toggle.checked));
		routeMap.setBaseMap(value, Object.fromEntries(layers.map(({ name, toggle }) => [name, toggle.checked])));
	}

	const stored = options.find(({ value }) => value === localStorage.getItem(BASE_MAP_KEY));
	if (stored) {
		stored.checked = true;
	}
	choices.addEventListener("change", update);
	for (const { key, toggle } of layers) {
		toggle.checked = localStorage.getItem(key) === "true";
		toggle.addEventListener("change", update);
	}
	routeMap.map.on("zoom", updateContoursNote);
	update();
}

/** The list of layers can be closed and still tells how many are shown. Needs the restored choice of all layers. */
export function setupLayerList() {
	const list = document.querySelector("#layers");
	const count = document.querySelector("#layers-count");

	function update() {
		const shown = list.querySelectorAll("input:checked").length;
		count.textContent = shown > 0 ? `(${shown} an)` : "";
	}

	list.open = localStorage.getItem(LAYERS_OPEN_KEY) === "true";
	list.addEventListener("toggle", () => localStorage.setItem(LAYERS_OPEN_KEY, list.open));
	list.addEventListener("change", update);
	update();
}
