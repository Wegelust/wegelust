import { call } from "./api.js";

const REFRESH_INTERVAL = 3000;

document.querySelector("#copy-link")?.addEventListener("click", async ({ target }) => {
	const link = document.querySelector("#link");
	link.select();
	await navigator.clipboard.writeText(link.value);
	target.textContent = "Kopiert";
});

/** Shows how far the import is, without disturbing the choice of another region. */
async function refreshRegions() {
	const regions = document.querySelector("#regions");
	if (regions?.dataset.importing !== "true") {
		return;
	}
	// somebody is about to remove a region
	if (!regions.querySelector("details[open]")) {
		const response = await call(location.pathname, { cache: "no-store" }).catch(() => null);
		if (response?.ok) {
			const page = new DOMParser().parseFromString(await response.text(), "text/html");
			regions.replaceWith(page.querySelector("#regions"));
		}
	}
	setTimeout(refreshRegions, REFRESH_INTERVAL);
}

setTimeout(refreshRegions, REFRESH_INTERVAL);
