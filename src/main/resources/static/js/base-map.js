import { setupMapPopover } from "./map-popover.js";
import { remember, remembered } from "./remembered.js";
import { CONTOUR_MINZOOM, TRAILS_MINZOOM } from "./route-map.js";

const LAYERS = [
	{ name: "cycleRoutes", toggle: "#cycle-routes-toggle" },
	{ name: "mtbTrails", toggle: "#mtb-trails-toggle" },
	{ name: "hillshading", toggle: "#hillshading-toggle" },
	{ name: "contours", toggle: "#contours-toggle" },
	{ name: "terrain", toggle: "#terrain-toggle", opaque: true },
];

/** The opacity of a layer is folded out next to its name, and only offered while the layer is shown. */
function setupOpacity(routeMap, name, toggle) {
	const layer = toggle.closest(".layer");
	const button = layer.querySelector(".layer__button");
	const value = layer.querySelector(".layer__value");
	const opacity = layer.querySelector(".layer__opacity");
	const slider = layer.querySelector(".layer__slider");
	const key = `${name}Opacity`;

	function expand(expanded) {
		button.setAttribute("aria-expanded", expanded);
		opacity.hidden = !expanded;
		// The tooltip would cover the slider above, and the label next to the slider says the same.
		if (expanded) {
			delete button.dataset.tooltip;
		} else {
			button.title = "Deckkraft ändern";
		}
	}

	function apply() {
		value.textContent = `${slider.value} %`;
		slider.setAttribute("aria-valuetext", value.textContent);
		routeMap.setLayerOpacity(name, slider.valueAsNumber / 100);
	}

	function updateButton() {
		button.hidden = !toggle.checked;
		if (!toggle.checked) {
			expand(false);
		}
	}

	slider.value = remembered.map[key];
	button.addEventListener("click", () => {
		expand(opacity.hidden);
		if (!opacity.hidden) {
			slider.focus();
		}
	});
	slider.addEventListener("input", apply);
	// only once the slider is released
	slider.addEventListener("change", () => remember("map", { [key]: slider.valueAsNumber }));
	toggle.addEventListener("change", updateButton);
	apply();
	updateButton();
}

/** Lets the user choose the map and the layers on top of it. The choice is remembered. */
export function setupBaseMap(routeMap) {
	const choices = document.querySelector("#base-map");
	const options = [...choices.querySelectorAll("input")];
	const notes = [
		{ toggle: "#contours-toggle", note: "#contours-note", minzoom: CONTOUR_MINZOOM },
		{ toggle: "#mtb-trails-toggle", note: "#mtb-trails-note", minzoom: TRAILS_MINZOOM },
	].map(({ toggle, note, minzoom }) => ({ toggle: document.querySelector(toggle), note: document.querySelector(note), minzoom }));
	const trails = document.querySelector("#mtb-trails-toggle");
	const trailsLegend = document.querySelector("#mtb-trails-legend");
	const layers = LAYERS.map(({ toggle, ...layer }) => ({ ...layer, toggle: document.querySelector(toggle) }))
		// the cycle routes can be switched off by the server
		.filter(({ toggle }) => toggle);

	const chosenMap = () => options.find(({ checked }) => checked).value;
	const shownLayers = () => Object.fromEntries(layers.map(({ name, toggle }) => [name, toggle.checked]));

	/** Without them, nothing would seem to happen when the contour lines or the trails are switched on. */
	function updateNotes() {
		for (const { toggle, note, minzoom } of notes) {
			note.hidden = !toggle.checked || routeMap.map.getZoom() >= minzoom;
		}
	}

	function update() {
		updateNotes();
		trailsLegend.hidden = !trails.checked;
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
	for (const { name, toggle, opaque } of layers) {
		toggle.checked = remembered.map[name];
		toggle.addEventListener("change", () => {
			remember("map", { [name]: toggle.checked });
			update();
		});
		if (!opaque) {
			setupOpacity(routeMap, name, toggle);
		}
	}
	// From above the mountains would look flat. Only when switched, otherwise the map keeps the angle it was left with.
	const terrain = document.querySelector("#terrain-toggle");
	terrain.addEventListener("change", () => routeMap.tilt(terrain.checked));
	routeMap.map.on("zoom", updateNotes);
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
