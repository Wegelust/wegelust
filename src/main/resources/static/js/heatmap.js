import { loadHeatmap } from "./api.js";
import { setupMapPopover } from "./map-popover.js";
import { panelMessage, watchReachability } from "./reachability.js";
import { remember, remembered } from "./remembered.js";

const OFF = "OFF";
const ALL = "ALL";

/** Lets the user choose which rides the map shows. The result reloads them after the recordings have changed. */
export function setupHeatmap(routeMap) {
	const button = document.querySelector("#heatmap-button");
	const popover = document.querySelector("#heatmap-choice");
	const options = document.querySelector("#heatmap-options");
	const note = document.querySelector("#heatmap-note");
	/** What has been loaded so far, by choice. */
	let loaded = new Map();
	/** Counts updates, to ignore answers that are no longer needed. */
	let updates = 0;

	const choice = () => options.querySelector("input:checked").value;

	function showNote(text) {
		note.textContent = text;
		note.hidden = !text;
	}

	async function update({ fade = true } = {}) {
		const current = ++updates;
		const chosen = choice();
		button.classList.toggle("map-control__button--on", chosen !== OFF);
		note.hidden = true;
		if (chosen === OFF) {
			routeMap.setHeatmap(null);
			return;
		}
		const cache = loaded;
		try {
			if (!cache.has(chosen)) {
				cache.set(chosen, await loadHeatmap(chosen === ALL ? null : chosen));
			}
		} catch (error) {
			if (current === updates) {
				routeMap.setHeatmap(null);
				showNote(panelMessage(error));
			}
			return;
		}
		if (current !== updates) {
			return;
		}
		const data = cache.get(chosen);
		routeMap.setHeatmap(data, { fade });
		if (data.features.length === 0) {
			showNote(chosen === ALL
				? "Noch keine Aufzeichnungen. Importiere GPX-Dateien unter „Import“."
				: "Keine Aufzeichnungen mit diesem Rad.");
		}
	}

	const option = [...options.querySelectorAll("input")].find(({ value }) => value === remembered.map.heatmap);
	if (option) {
		option.checked = true;
	}
	options.addEventListener("change", () => {
		remember("map", { heatmap: choice() });
		update();
	});
	setupMapPopover(popover);
	watchReachability((problem) => {
		if (!problem && choice() !== OFF && !loaded.has(choice())) {
			update();
		}
	});
	update();

	return () => {
		loaded = new Map();
		// most of the lines stay the same
		update({ fade: false });
	};
}
