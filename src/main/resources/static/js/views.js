const TOURS = "/touren";
const TITLES = { planner: "Route planen", tours: "Touren" };

/**
 * Planner and tours are views of one page. Links and forms are handled here instead of by the browser,
 * so that the map and an unfinished route stay when switching between them.
 */
export function setupViews({ openTour, currentTour, fitRoute, recordingsChanged }) {
	const panels = { planner: document.querySelector("#panel"), tours: document.querySelector("#tours") };
	const errorMessage = document.querySelector("#tours-error");
	const toursVisible = () => document.body.dataset.view === "tours";
	let request = null;

	const currentUrl = () => (currentTour() ? `${TOURS}/${currentTour()}` : "/");

	function updateNavigation() {
		document.querySelectorAll("[data-nav]").forEach((link) => {
			const active = link.dataset.nav === document.body.dataset.view && link.matches("nav *");
			link.toggleAttribute("aria-current", active);
			if (active) {
				link.setAttribute("aria-current", "page");
			}
			if (link.dataset.nav === "planner") {
				// back to the current route, or to a new one if that is already visible
				link.href = toursVisible() ? currentUrl() : "/";
			}
		});
	}

	function show(view) {
		document.body.dataset.view = view;
		document.title = TITLES[view];
		Object.entries(panels).forEach(([name, panel]) => {
			panel.hidden = name !== view;
		});
		updateNavigation();
	}

	/** Loads the list of tours. A form that is sent answers with the changed list. False if that failed. */
	async function loadTours(url, options = {}) {
		request?.abort();
		const current = new AbortController();
		request = current;
		errorMessage.hidden = true;
		try {
			const response = await fetch(url, { cache: "no-store", ...options, signal: options.method ? undefined : current.signal });
			if (!response.ok) {
				throw new Error("Das hat nicht geklappt. Bitte die Eingaben prüfen.");
			}
			const page = new DOMParser().parseFromString(await response.text(), "text/html");
			document.querySelector("#tours-content").replaceWith(page.querySelector("#tours-content"));
			return true;
		} catch (error) {
			if (error.name !== "AbortError") {
				errorMessage.textContent = error instanceof TypeError
					? "Radtour ist nicht erreichbar. Läuft die Anwendung noch?"
					: error.message;
				errorMessage.hidden = false;
			}
			return false;
		}
	}

	/** Shows the view for a path. False if the path is not one of the views. */
	function navigate(path, { push = false, newRoute = false } = {}) {
		const tour = path.match(/^\/touren\/(\d+)$/)?.[1] ?? null;
		if (path !== "/" && path !== TOURS && !tour) {
			return false;
		}
		if (push && path !== location.pathname) {
			history.pushState(null, "", path);
		}
		if (path === TOURS) {
			// the panel appears together with its content
			loadTours(TOURS).then(() => location.pathname === TOURS && show("tours"));
			return true;
		}
		show("planner");
		if (newRoute || tour !== currentTour()) {
			openTour(tour);
		} else if (push && tour) {
			fitRoute();
		}
		return true;
	}

	document.addEventListener("click", (event) => {
		const link = event.target.closest("a[href]");
		if (!link || event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey
			|| event.altKey || link.origin !== location.origin) {
			return;
		}
		if (navigate(link.pathname, { push: true, newRoute: "newRoute" in link.dataset })) {
			event.preventDefault();
		}
	});
	window.addEventListener("popstate", () => navigate(location.pathname));

	panels.tours.addEventListener("submit", async (event) => {
		event.preventDefault();
		const form = event.target;
		if (form.dataset.confirm && !confirm(form.dataset.confirm)) {
			return;
		}
		const path = new URL(form.action).pathname;
		const button = form.querySelector("[type=submit]");
		const body = new FormData(form);
		button.disabled = true;
		const done = await loadTours(form.action, { method: "POST", body });
		button.disabled = false;
		if (!done) {
			return;
		}
		if (toursVisible()) {
			// the button that had the focus is gone
			panels.tours.focus({ preventScroll: true });
		}
		if (currentTour() && path === `${TOURS}/${currentTour()}/delete`) {
			await openTour(null);
			updateNavigation();
		}
		if (path === `${TOURS}/import` || path.startsWith("/aufzeichnungen/")) {
			recordingsChanged();
		}
	});

	return {
		toursVisible,
		/** A new route has got its own address. */
		tourSaved() {
			if (!toursVisible()) {
				history.replaceState(null, "", currentUrl());
			}
			updateNavigation();
		},
	};
}
