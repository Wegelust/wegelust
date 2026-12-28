import { loadHeatmap } from "./api.js";

const STORAGE_KEY = "radtour.heatmap";
const ALL = "ALL";

/** Lets the user choose which rides the map shows. The result reloads them after the recordings have changed. */
export function setupHeatmap(routeMap) {
	const button = document.querySelector("#heatmap-button");
	const popover = document.querySelector("#heatmap-choice");
	const options = document.querySelector("#heatmap-options");
	const legend = document.querySelector("#heatmap-legend");
	const note = document.querySelector("#heatmap-note");
	/** What has been loaded so far, by choice. */
	let loaded = new Map();
	/** Counts updates, to ignore answers that are no longer needed. */
	let updates = 0;

	/** Empty if no rides are shown. */
	const choice = () => options.querySelector("input:checked").value;

	function showNote(text) {
		note.textContent = text;
		note.hidden = false;
	}

	async function update({ fade = true } = {}) {
		const current = ++updates;
		const chosen = choice();
		localStorage.setItem(STORAGE_KEY, chosen);
		button.classList.toggle("heatmap-button--on", chosen !== "");
		legend.hidden = true;
		note.hidden = true;
		if (!chosen) {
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
				showNote(error.message);
			}
			return;
		}
		if (current !== updates) {
			return;
		}
		const data = cache.get(chosen);
		routeMap.setHeatmap(data, { fade });
		if (data.features.length > 0) {
			legend.hidden = false;
		} else {
			showNote(chosen === ALL
				? "Noch keine Aufzeichnungen. Importiere GPX-Dateien unter „Import“."
				: "Keine Aufzeichnungen mit diesem Rad.");
		}
	}

	const remembered = localStorage.getItem(STORAGE_KEY);
	const option = [...options.querySelectorAll("input")].find(({ value }) => value === remembered);
	if (option) {
		option.checked = true;
	}
	options.addEventListener("change", () => update());
	popover.addEventListener("toggle", ({ newState }) => {
		if (newState === "open") {
			options.querySelector("input:checked").focus();
		}
	});
	// closes only the popover, not the tour or place behind it as well
	document.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && popover.matches(":popover-open")) {
			event.preventDefault();
			popover.hidePopover();
		}
	}, true);
	// a click on the map that closes the popover does nothing else, such as adding a waypoint
	let closing = false;
	document.addEventListener("pointerdown", ({ target }) => {
		closing = popover.matches(":popover-open") && Boolean(target.closest("#map"));
	}, true);
	document.addEventListener("click", (event) => {
		if (closing && event.target.closest("#map")) {
			event.stopPropagation();
		}
		closing = false;
	}, true);
	update();

	return () => {
		loaded = new Map();
		// most of the lines stay the same
		update({ fade: false });
	};
}
