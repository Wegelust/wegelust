import { updateSettings } from "./api.js";

/** The form with the rules for pauses and climbs. `open` forgets what has not been saved. */
export function setupPreferences() {
	const form = document.querySelector("#preferences-form");
	const status = document.querySelector("#preferences-status");
	const errorMessage = document.querySelector("#preferences-error");
	const inputs = [...form.querySelectorAll("input")];
	const state = document.querySelector("#preferences-state");

	function show(element, message) {
		element.textContent = message;
		element.hidden = !message;
	}

	function clearMessages() {
		show(status, "");
		show(errorMessage, "");
	}

	/** In the list of the settings, for the values that have been saved. */
	function showState() {
		const changed = inputs.some((input) => Number(input.defaultValue) !== Number(input.dataset.default));
		state.textContent = changed ? "Angepasst" : "Standard";
		state.classList.toggle("is-changed", changed);
	}

	form.addEventListener("input", clearMessages);
	document.querySelector("#preferences-defaults").addEventListener("click", () => {
		inputs.forEach((input) => {
			input.value = input.dataset.default;
		});
		show(errorMessage, "");
		show(status, "Standardwerte eingetragen, aber noch nicht gespeichert.");
	});
	form.addEventListener("submit", async (event) => {
		event.preventDefault();
		clearMessages();
		const button = form.querySelector("[type=submit]");
		button.disabled = true;
		try {
			await updateSettings(Object.fromEntries(inputs.map((input) => [input.name, input.valueAsNumber])));
			inputs.forEach((input) => {
				input.defaultValue = input.value;
			});
			showState();
			show(status, "Gespeichert.");
		} catch (error) {
			show(errorMessage, error.message);
		} finally {
			button.disabled = false;
		}
	});

	return {
		open() {
			form.reset();
			clearMessages();
		},
	};
}
