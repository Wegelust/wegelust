import { updateSettings } from "./api.js";
import { panelMessage } from "./reachability.js";

/**
 * The groups with the rules for pauses and climbs and with the speed. Each of them is a form that only saves its own values.
 * `open` forgets what has not been saved and closes all groups of the page.
 */
export function setupPreferences() {
	const page = document.querySelector("#tour-settings");
	const forms = [...page.querySelectorAll("form.preferences")];
	const allInputs = forms.flatMap((form) => [...form.querySelectorAll("input")]);
	const state = document.querySelector("#preferences-state");

	function show(element, message) {
		element.textContent = message;
		element.hidden = !message;
	}

	/** In the list of the settings, for the values that have been saved. */
	function showState() {
		const changed = allInputs.some((input) => Number(input.defaultValue) !== Number(input.dataset.default));
		state.textContent = changed ? "Angepasst" : "Standard";
		state.classList.toggle("is-changed", changed);
	}

	/** Next to the title of a closed group, for the values that have been saved. */
	function showSummary(form) {
		form.closest("details").querySelector(".disclosure__value").textContent = form.dataset.summary.replace(/{(\w+)}/g,
			(_, name) => Number(form.elements[name].defaultValue).toLocaleString("de-DE"));
	}

	function setupForm(form) {
		showSummary(form);
		const inputs = [...form.querySelectorAll("input")];
		const buttons = [...form.querySelectorAll("button")];
		const status = form.querySelector("[role=status]");
		const errorMessage = form.querySelector("[role=alert]");

		function clearMessages() {
			show(status, "");
			show(errorMessage, "");
		}

		form.addEventListener("input", clearMessages);
		form.addEventListener("reset", clearMessages);
		form.querySelector("[data-defaults]").addEventListener("click", () => {
			inputs.forEach((input) => {
				input.value = input.dataset.default;
			});
			show(errorMessage, "");
			show(status, "Standardwerte eingetragen, aber noch nicht gespeichert.");
		});
		form.addEventListener("submit", async (event) => {
			event.preventDefault();
			clearMessages();
			buttons.forEach((button) => {
				button.disabled = true;
			});
			const entered = new Map(inputs.map((input) => [input, input.value]));
			try {
				// of the other groups what has been saved before
				await updateSettings(Object.fromEntries(allInputs.map((input) => [input.name, Number(entered.get(input) ?? input.defaultValue)])));
				entered.forEach((value, input) => {
					input.defaultValue = value;
				});
				showState();
				showSummary(form);
				show(status, "Gespeichert.");
			} catch (error) {
				show(errorMessage, panelMessage(error, "Nicht gespeichert."));
			} finally {
				buttons.forEach((button) => {
					button.disabled = false;
				});
			}
		});
	}

	forms.forEach(setupForm);

	return {
		open() {
			forms.forEach((form) => form.reset());
			page.querySelectorAll("details").forEach((group) => {
				group.open = false;
			});
		},
	};
}
