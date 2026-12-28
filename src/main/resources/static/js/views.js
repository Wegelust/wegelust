import { createTourLines } from "./tour-lines.js";

const TOURS = "/touren";
const IMPORT = "/import";
const TITLES = { planner: "Route planen", tours: "Touren", import: "GPX importieren" };

/** The view, and the tour to edit, that belong to a path, or null if it is not one of the views. */
function parse(path) {
	if (path === "/") {
		return { path, view: "planner", id: null };
	}
	if (path === IMPORT) {
		return { path, view: "import", id: null };
	}
	if (/^\/aufzeichnungen\/\d+$/.test(path)) {
		return { path, view: "tours", id: null };
	}
	const match = path.match(/^\/touren(?:\/(\d+)(\/bearbeiten)?)?$/);
	return match && { path, view: match[2] ? "planner" : "tours", id: match[1] ?? null };
}

/**
 * Planner, tours and import are views of one page. Links and forms are handled here instead of by the browser,
 * so that the map stays when switching between them. Leaving the planner ends planning, therefore the user
 * is asked what to do with a route that has not been saved.
 */
export function setupViews({ routeMap, planner, showTour, recordingsChanged }) {
	const panels = {
		planner: document.querySelector("#panel"),
		tours: document.querySelector("#tours"),
		import: document.querySelector("#import"),
	};
	const errorMessage = document.querySelector("#tours-error");
	const importError = document.querySelector("#import-error");
	const dialog = document.querySelector("#leave");
	const dialogForm = document.querySelector("#leave-form");
	const dialogError = document.querySelector("#leave-error");
	const toursVisible = () => document.body.dataset.view === "tours";
	const lines = createTourLines(routeMap, panels.tours, (path) => navigate(parse(path ?? TOURS), true));

	let current = parse(location.pathname);
	/** Where to go once the dialog is answered. */
	let pending = null;
	let savedId = null;
	/** Counts navigations, to ignore answers that belong to a previous one. */
	let navigations = 0;
	let request = null;

	const unsaved = () => current.view === "planner" && planner.hasUnsavedChanges();

	function showError(element, message) {
		element.textContent = message;
		element.hidden = !message;
	}

	function show(view) {
		const hadFocus = Object.entries(panels)
			.some(([name, panel]) => name !== view && panel.contains(document.activeElement));
		document.body.dataset.view = view;
		document.title = TITLES[view];
		Object.entries(panels).forEach(([name, panel]) => {
			panel.hidden = name !== view;
		});
		document.querySelectorAll("nav [data-nav]").forEach((link) => {
			if (link.dataset.nav === view) {
				link.setAttribute("aria-current", "page");
			} else {
				link.removeAttribute("aria-current");
			}
		});
		if (hadFocus) {
			panels[view].focus({ preventScroll: true });
		}
	}

	/**
	 * Loads the list of tours. A form that is sent answers with the changed list. False if that failed,
	 * the reason is shown in `errorElement`.
	 */
	async function loadTours(url, options = {}, errorElement = errorMessage) {
		request?.abort();
		const controller = new AbortController();
		request = controller;
		showError(errorElement, "");
		try {
			const response = await fetch(url, { cache: "no-store", ...options, signal: options.method ? undefined : controller.signal });
			if (!response.ok) {
				throw new Error("Das hat nicht geklappt. Bitte die Eingaben prüfen.");
			}
			const page = new DOMParser().parseFromString(await response.text(), "text/html");
			document.querySelector("#tours-content").replaceWith(page.querySelector("#tours-content"));
			markSelected();
			return true;
		} catch (error) {
			if (error.name !== "AbortError") {
				showError(errorElement, error instanceof TypeError
					? "Radtour ist nicht erreichbar. Läuft die Anwendung noch?"
					: error.message);
			}
			return false;
		}
	}

	/** The result is the selected entry of the list, if there is one. */
	function markSelected() {
		let selected = null;
		panels.tours.querySelectorAll("[data-path]").forEach((item) => {
			const name = item.querySelector(".tour-list__name");
			if (item.dataset.path === current.path) {
				name.setAttribute("aria-current", "true");
				selected = item;
			} else {
				name.removeAttribute("aria-current");
			}
		});
		return selected;
	}

	async function select({ path }, navigation, animate) {
		const item = markSelected();
		lines.setSelected(item && path);
		if (path === TOURS) {
			showTour(null);
			return;
		}
		if (!item) {
			showTour(null);
			showError(errorMessage, "Diese Strecke gibt es nicht mehr.");
			return;
		}
		item.scrollIntoView({ block: "nearest" });
		try {
			const tour = await lines.load(path);
			if (navigation === navigations) {
				showTour(tour, animate);
			}
		} catch (error) {
			if (navigation === navigations) {
				showTour(null);
				showError(errorMessage, error.message);
			}
		}
	}

	/** With `listLoaded` the list of tours is already up to date. */
	async function open(target, listLoaded = false) {
		const navigation = ++navigations;
		current = target;
		if (target.view === "planner") {
			lines.hide();
			show("planner");
			planner.open(target.id);
			return;
		}
		if (target.view === "import") {
			lines.hide();
			planner.close();
			showError(importError, "");
			show("import");
			return;
		}
		if (toursVisible()) {
			showError(errorMessage, "");
			select(target, navigation, true);
			return;
		}
		// the panel appears together with its content
		const loaded = listLoaded || await loadTours(TOURS);
		if (navigation !== navigations) {
			return;
		}
		planner.close();
		show("tours");
		if (loaded) {
			showLines();
			select(target, navigation, false);
		}
	}

	async function showLines() {
		try {
			await lines.show();
		} catch (error) {
			showError(errorMessage, error.message);
		}
	}

	function goToPending() {
		const { target, push } = pending;
		if (push && target.path !== location.pathname) {
			history.pushState(null, "", target.path);
		}
		open(target);
	}

	/** The saved tour takes the place of the planner in the history. */
	function goToSavedTour() {
		const path = `${TOURS}/${savedId}`;
		history.replaceState(null, "", path);
		open(parse(path));
	}

	function askToLeave() {
		document.querySelector("#leave-title").textContent = current.id ? "Änderungen speichern?" : "Route speichern?";
		dialogForm.elements.name.value = planner.name();
		showError(dialogError, "");
		// also the answer if the dialog is closed with the escape key
		dialog.returnValue = "stay";
		dialog.showModal();
	}

	/** With `push` the path is added to the history, otherwise the browser has already done that. */
	function navigate(target, push) {
		if (target.view === "planner" && target.path === current.path) {
			if (dialog.open) {
				dialog.close("stay");
			}
			return;
		}
		pending = { target, push };
		if (dialog.open) {
			return;
		}
		if (unsaved()) {
			askToLeave();
		} else {
			goToPending();
		}
	}

	dialog.addEventListener("close", () => {
		if (dialog.returnValue === "discard" || (dialog.returnValue === "saved" && pending.target.view !== "tours")) {
			goToPending();
		} else if (dialog.returnValue === "saved") {
			goToSavedTour();
		} else if (location.pathname !== current.path) {
			// the back button has already changed the address
			history.pushState(null, "", current.path);
		}
	});
	document.querySelector("#leave-discard").addEventListener("click", () => dialog.close("discard"));
	document.querySelector("#leave-stay").addEventListener("click", () => dialog.close("stay"));
	dialogForm.addEventListener("submit", async (event) => {
		event.preventDefault();
		const button = dialogForm.querySelector("[type=submit]");
		button.disabled = true;
		showError(dialogError, "");
		try {
			const id = await planner.save(dialogForm.elements.name.value.trim());
			if (id) {
				tourSaved(id);
			}
		} catch (error) {
			showError(dialogError, error.message);
		} finally {
			button.disabled = false;
		}
	});

	function tourSaved(id) {
		savedId = id;
		if (dialog.open) {
			dialog.close("saved");
		} else {
			goToSavedTour();
		}
	}

	document.addEventListener("click", (event) => {
		const link = event.target.closest("a[href]");
		if (!link || event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey
			|| event.altKey || link.origin !== location.origin) {
			return;
		}
		const target = parse(link.pathname);
		if (target) {
			event.preventDefault();
			navigate(target, true);
		}
	});
	window.addEventListener("popstate", () => {
		const target = parse(location.pathname);
		if (target) {
			navigate(target, false);
		}
	});
	window.addEventListener("beforeunload", (event) => {
		if (unsaved()) {
			event.preventDefault();
		}
	});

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
		if (toursVisible()) {
			showLines();
		}
		if (path === `${current.path}/delete`) {
			history.replaceState(null, "", TOURS);
			open(parse(TOURS));
		}
		if (path.startsWith("/aufzeichnungen/")) {
			recordingsChanged();
		}
	});

	/** The list of tours tells what has been imported. */
	panels.import.addEventListener("submit", async (event) => {
		event.preventDefault();
		const form = event.target;
		const button = form.querySelector("[type=submit]");
		const body = new FormData(form);
		button.disabled = true;
		const done = await loadTours(form.action, { method: "POST", body }, importError);
		button.disabled = false;
		if (!done) {
			return;
		}
		form.reset();
		recordingsChanged();
		if (current.view === "import") {
			history.pushState(null, "", TOURS);
			open(parse(TOURS), true);
		} else if (toursVisible()) {
			showLines();
		}
	});

	if (toursVisible()) {
		showLines();
		select(current, ++navigations, false);
	} else {
		open(current);
	}

	return { plannerVisible: () => document.body.dataset.view === "planner", tourSaved };
}
