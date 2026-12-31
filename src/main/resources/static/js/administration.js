import { call } from "./api.js";

const REFRESH_INTERVAL = 3000;

/** The content of the administration and the settings is loaded later, and again after each change. */
document.addEventListener("click", async ({ target }) => {
	if (!target.dataset?.copy) {
		return;
	}
	const field = document.querySelector(target.dataset.copy);
	try {
		await navigator.clipboard.writeText(field.value);
	} catch {
		// ready to be copied with the keyboard
		field.select();
		return;
	}
	target.textContent = "Kopiert";
});

let refreshing = false;

/** Shows how far the import is, without disturbing the choice of another region. */
async function refreshRegions() {
	const regions = document.querySelector("#regions");
	// somebody may be about to remove a region
	if (refreshing || regions?.dataset.importing !== "true" || regions.querySelector("details[open]")) {
		return;
	}
	refreshing = true;
	try {
		const response = await call("/verwaltung/regionen", { cache: "no-store" });
		if (response.ok) {
			const page = new DOMParser().parseFromString(await response.text(), "text/html");
			regions.replaceWith(page.querySelector("#regions"));
		}
	} catch {
		// it would ask to sign in again and again
		regions.dataset.importing = "false";
	} finally {
		refreshing = false;
	}
}

setInterval(refreshRegions, REFRESH_INTERVAL);
