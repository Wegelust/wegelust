import { loadHeatmap } from "./api.js";

const STORAGE_KEY = "radtour.heatmap";

/** Switches the layer with all rides on and off. The result reloads it after the recordings have changed. */
export function setupHeatmap(routeMap) {
	const toggle = document.querySelector("#heatmap-toggle");
	const legend = document.querySelector("#heatmap-legend");
	const note = document.querySelector("#heatmap-note");
	let data;

	async function update() {
		localStorage.setItem(STORAGE_KEY, toggle.checked);
		legend.hidden = true;
		note.hidden = true;
		if (!toggle.checked) {
			routeMap.setHeatmap(null);
			return;
		}
		try {
			data ??= await loadHeatmap();
		} catch (error) {
			note.textContent = error.message;
			note.hidden = false;
			return;
		}
		if (!toggle.checked) {
			return;
		}
		if (data.features.length === 0) {
			note.textContent = "Noch keine Aufzeichnungen. Importiere GPX-Dateien unter „Import“.";
			note.hidden = false;
		} else {
			legend.hidden = false;
			routeMap.setHeatmap(data);
		}
	}

	toggle.checked = localStorage.getItem(STORAGE_KEY) === "true";
	toggle.addEventListener("change", update);
	if (toggle.checked) {
		update();
	}

	return () => {
		data = undefined;
		update();
	};
}
