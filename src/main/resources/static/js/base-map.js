import { setupMapPopover } from "./map-popover.js";
import { remember, remembered } from "./remembered.js";
import { CONTOUR_MINZOOM } from "./route-map.js";

const LAYERS = [
	{ name: "cycleRoutes", toggle: "#cycle-routes-toggle" },
	{ name: "hillshading", toggle: "#hillshading-toggle" },
	{ name: "contours", toggle: "#contours-toggle" },
	// shown by highlights.js, here it is only remembered
	{ name: "highlights", toggle: "#highlights-toggle" },
];

/** Lets the user choose the map and the layers on top of it. The choice is remembered. */
export function setupBaseMap(routeMap) {
	const choices = document.querySelector("#base-map");
	const options = [...choices.querySelectorAll("input")];
	const contours = document.querySelector("#contours-toggle");
	const contoursNote = document.querySelector("#contours-note");
	const layers = LAYERS.map(({ toggle, ...layer }) => ({ ...layer, toggle: document.querySelector(toggle) }))
		// the cycle routes can be switched off by the server
		.filter(({ toggle }) => toggle);

	const chosenMap = () => options.find(({ checked }) => checked).value;
	const shownLayers = () => Object.fromEntries(layers.map(({ name, toggle }) => [name, toggle.checked]));

	/** Without it, nothing would seem to happen when the contour lines are switched on. */
	function updateContoursNote() {
		contoursNote.hidden = !contours.checked || routeMap.map.getZoom() >= CONTOUR_MINZOOM;
	}

	function update() {
		updateContoursNote();
		routeMap.setBaseMap(chosenMap(), shownLayers());
	}

	/** An invalid key is answered with a text instead of an image. Single missing images are no reason to give up. */
	async function isSatelliteRejected() {
		const url = document.body.dataset.satelliteUrl.replace(/\{[xyz]\}/g, "0");
		const response = await fetch(url, { cache: "no-store" }).catch(() => null);
		return Boolean(response) && !(response.ok && response.headers.get("Content-Type")?.startsWith("image/"));
	}

	let checked = false;
	routeMap.map.on("error", async ({ sourceId }) => {
		if (sourceId !== "satellite" || checked) {
			return;
		}
		checked = true;
		if (await isSatelliteRejected()) {
			const satellite = options.find(({ value }) => value === "satellite");
			satellite.disabled = true;
			// only for now, the choice stays remembered
			options.find(({ value }) => value === "standard").checked = true;
			document.querySelector("#satellite-note").hidden = false;
			update();
		}
	});

	const stored = options.find(({ value, disabled }) => !disabled && value === remembered.map.baseMap.toLowerCase());
	if (stored) {
		stored.checked = true;
	}
	choices.addEventListener("change", () => {
		remember("map", { baseMap: chosenMap().toUpperCase() });
		update();
	});
	for (const { name, toggle } of layers) {
		toggle.checked = remembered.map[name];
		toggle.addEventListener("change", () => {
			remember("map", { [name]: toggle.checked });
			update();
		});
	}
	routeMap.map.on("zoom", updateContoursNote);
	update();
}

/** The button for the layers tells how many are shown. Needs the restored choice of all layers. */
export function setupLayerList() {
	const list = document.querySelector("#layers");
	const count = document.querySelector("#layers-count");

	function update() {
		const shown = list.querySelectorAll("input:checked").length;
		count.textContent = shown > 0 ? `(${shown})` : "";
	}

	setupMapPopover(list);
	list.addEventListener("change", update);
	update();
}
