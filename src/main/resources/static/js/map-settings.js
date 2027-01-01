import { updateMapSettings } from "./api.js";
import { panelMessage } from "./reachability.js";

/** The page with the look and behavior of the map. Each choice applies and is saved at once. `onChange` receives the values. */
export function setupMapSettings({ onChange }) {
	const form = document.querySelector("#map-settings-form");
	const errorMessage = document.querySelector("#map-settings-error");
	const state = document.querySelector("#map-settings-state");
	/** One after the other, so that an older choice never replaces a newer one. */
	let saving = Promise.resolve();

	function showError(message) {
		errorMessage.textContent = message;
		errorMessage.hidden = !message;
	}

	/** In the list of the settings. */
	function showState() {
		const changed = [...form.querySelectorAll("input:checked")].some((option) => option.dataset.default !== "true");
		state.textContent = changed ? "Angepasst" : "Standard";
		state.classList.toggle("is-changed", changed);
	}

	form.addEventListener("submit", (event) => event.preventDefault());
	form.addEventListener("change", () => {
		const values = Object.fromEntries(new FormData(form));
		onChange(values);
		showState();
		saving = saving.then(() => updateMapSettings(values)).then(() => showError(""), (error) => showError(panelMessage(error, "Nicht gespeichert.")));
	});
}
