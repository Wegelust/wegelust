import { setupAchievements } from "./achievements.js";
import "./administration.js";
import { call, previewImport } from "./api.js";
import { setupCoverage } from "./coverage.js";
import { setupFileDrop } from "./file-drop.js";
import { setupGarminRides } from "./garmin-rides.js";
import { bikeOf, setupImportFiles } from "./import-files.js";
import { setupImportPreview } from "./import-preview.js";
import { readKomootFolder } from "./komoot-export.js";
import { setupKomootImport } from "./komoot-import.js";
import { setupMapSettings } from "./map-settings.js";
import "./passkeys.js";
import { setupPreferences } from "./preferences.js";
import { panelMessage, watchReachability } from "./reachability.js";
import { setupShare } from "./share.js";
import { isEnded } from "./sign-in.js";
import { setupTourEdit } from "./tour-edit.js";
import { createTourLines } from "./tour-lines.js";

const TITLES = {
	planner: "Route planen", tours: "Touren", import: "Dateien importieren", "komoot-export": "Touren aus Komoot exportieren",
	"komoot-tours": "Touren aus Komoot importieren", settings: "Einstellungen",
	"map-settings": "Karte", "tour-settings": "Touren", equipment: "Fahrrad und Zubehör", help: "Hilfe", support: "Unterstützen",
	services: "Verbundene Dienste", account: "Konto", administration: "Verwaltung",
};
const VIEWS = {
	"/": "planner", "/import": "import", "/import/komoot": "komoot-export", "/import/komoot/touren": "komoot-tours",
	"/einstellungen": "settings", "/einstellungen/karte": "map-settings",
	"/einstellungen/touren": "tour-settings", "/einstellungen/fahrrad": "equipment", "/einstellungen/hilfe": "help",
	"/einstellungen/unterstuetzen": "support",
	"/einstellungen/dienste": "services", "/konto": "account",
	"/verwaltung/nutzer": "administration", "/verwaltung/regionen": "administration", "/verwaltung/karten": "administration",
};
/** Pages of a view. They are shown next to it and have no own link in the navigation. */
const PARENTS = {
	"komoot-export": "import", "komoot-tours": "import",
	"map-settings": "settings", "tour-settings": "settings", equipment: "settings", help: "settings", support: "settings",
	services: "settings", account: "settings", administration: "settings",
};
/** What pages contain is loaded when they are opened, because it may have changed and does not belong into every page. */
const PAGE_CONTENTS = {
	help: "#help-data", services: "#services-content", account: "#account-content", administration: "#administration-content",
};
/** Where it is said that something in the settings needs attention. */
const NOTICES = ["#settings-notice", "#services-state", "#administration-state"];
/** Where a page leads to when it is closed. */
const PARENT_PATHS = { import: "/import", settings: "/einstellungen" };
const ACCOUNT = "/konto";
const KOMOOT_TOURS = "/import/komoot/touren";
/** There is a list of planned and one of ridden tours, and one of both with a public link. */
const LISTS = { planned: "/touren", ridden: "/aufzeichnungen", shared: "/touren/geteilt" };
/** Covers the list of the ridden tours. */
const ACHIEVEMENTS = "/erfolge";
/** What the panel of the tours contains for a path. */
const contentPath = ({ path, achievements }) => (achievements ? LISTS.ridden : path);

/**
 * The view that belongs to a path, or null if it is not one of the views. The planner may have the `id` of the tour
 * to edit, or the `source` that a new route follows. Tours have the `kind` of their list, and `selected` tells whether the path is one of them.
 */
function parse(path) {
	if (VIEWS[path]) {
		return { path, view: VIEWS[path], id: null };
	}
	if (path === ACHIEVEMENTS) {
		return { path, view: "tours", id: null, kind: "ridden", selected: false, achievements: true };
	}
	if (path === LISTS.shared) {
		return { path, view: "tours", id: null, kind: "shared", selected: false };
	}
	const edited = path.match(/^\/touren\/(\d+)\/bearbeiten$/);
	if (edited) {
		return { path, view: "planner", id: edited[1] };
	}
	const source = path.match(/^((?:\/touren|\/aufzeichnungen)\/\d+)\/planen$/);
	if (source) {
		return { path, view: "planner", id: null, source: source[1] };
	}
	const match = path.match(/^(\/touren|\/aufzeichnungen)(\/\d+)?$/);
	return match && {
		path, view: "tours", id: null, kind: match[1] === LISTS.ridden ? "ridden" : "planned", selected: Boolean(match[2]),
	};
}

/**
 * Planner, tours, import, settings and their pages are views of one page. Links and forms are handled here instead of by the browser,
 * so that the map stays when switching between them. Leaving the planner ends planning, therefore the user
 * is asked what to do with a route that has not been saved.
 */
export function setupViews({ routeMap, planner, showTour, showImport, deselectPlace, openHome, recordingsChanged: onRecordingsChanged }) {
	const panels = {
		planner: document.querySelector("#panel"),
		tours: document.querySelector("#tours"),
		import: document.querySelector("#import"),
		"komoot-export": document.querySelector("#komoot-export"),
		"komoot-tours": document.querySelector("#komoot-tours"),
		settings: document.querySelector("#preferences"),
		"map-settings": document.querySelector("#map-settings"),
		"tour-settings": document.querySelector("#tour-settings"),
		equipment: document.querySelector("#equipment"),
		help: document.querySelector("#help"),
		services: document.querySelector("#services"),
		account: document.querySelector("#account"),
		administration: document.querySelector("#administration"),
	};
	// only if this server has a page for it
	const support = document.querySelector("#support");
	if (support) {
		panels.support = support;
	}
	const pageLinks = [...document.querySelectorAll(".planner__panel a.forward")].filter(({ pathname }) => parse(pathname));
	const errorMessage = document.querySelector("#tours-error");
	const importError = document.querySelector("#import-error");
	const dialog = document.querySelector("#leave");
	const dialogForm = document.querySelector("#leave-form");
	const dialogError = document.querySelector("#leave-error");
	const toursVisible = () => document.body.dataset.view === "tours";
	const lines = createTourLines(routeMap, panels.tours, { onPreview: showPreviewed, onBackground: deselectPlace });
	const importForm = document.querySelector("#import-form");
	const importNote = document.querySelector("#import-note");
	const importFiles = setupImportFiles(importForm, (file) => openFiles([file]));
	const previewForm = document.querySelector("#import-preview");
	const importPreview = setupImportPreview(previewForm);
	const garminBlock = document.querySelector("#garmin-rides");
	const garminRides = garminBlock && setupGarminRides(garminBlock, somethingImported);
	const komootBlock = document.querySelector("#komoot-import");
	const komootImport = komootBlock && setupKomootImport(komootBlock, panels["komoot-tours"], document.querySelector("#komoot-map"),
		{ onRead: showKomootTours, onImported: somethingImported });
	const achievements = setupAchievements(panels.tours, document.querySelector("#map"));
	setupShare(panels.tours, { onChange: showBackLink });
	const preferences = setupPreferences();
	const coverage = setupCoverage(routeMap);
	setupMapSettings({
		onChange({ scrolling, mapStyle }) {
			routeMap.setScrolling(scrolling);
			routeMap.setMapStyle(mapStyle);
		},
	});

	// a form that was sent without this script has its own address
	let current = parse(location.pathname) ?? { path: location.pathname, view: document.body.dataset.view, id: null };
	/** What the panel of the tours contains. */
	let content = current.view === "tours" ? contentPath(current) : null;
	/** The paths of the only rides in the list, after their common line has been clicked. Null for all. */
	let group = null;
	/** Whether the selected tour was opened from the list of the shared ones, which is where it leads back to. */
	let fromShared = false;
	/** Search, group and scroll position of the lists, to find them unchanged after looking at a tour. */
	const listStates = {};
	/** Where to go once the dialog is answered. */
	let pending = null;
	let savedId = null;
	/** Counts navigations, to ignore answers that belong to a previous one. */
	let navigations = 0;
	/** The navigation whose content could not be loaded. */
	let failedNavigation = null;

	function recordingsChanged() {
		achievements.forget();
		onRecordingsChanged();
	}

	function somethingImported() {
		// what is new has to be visible
		Object.values(LISTS).forEach((list) => delete listStates[list]);
		lines.forgetRecordings();
		recordingsChanged();
	}

	/** Not if something else has been opened while the folder was read. */
	function showKomootTours(available) {
		const importVisible = current.view === "import" || PARENTS[current.view] === "import";
		if (available && importVisible && current.view !== "komoot-tours") {
			navigate(parse(KOMOOT_TOURS), true);
		} else if (!available && current.view === "komoot-tours") {
			navigate(parse(PARENT_PATHS.import), true);
		}
	}

	const unsaved = () => current.view === "planner" && planner.hasUnsavedChanges();

	function showError(element, message) {
		element.textContent = message;
		element.hidden = !message;
	}

	function showTitle() {
		document.title = current.achievements ? "Deine Erfolge" : TITLES[document.body.dataset.view];
	}

	function show(view) {
		const previous = document.body.dataset.view;
		const visible = (name) => name === view || name === PARENTS[view];
		const hadFocus = Object.entries(panels)
			.some(([name, panel]) => !visible(name) && panel.contains(document.activeElement));
		document.body.dataset.view = view;
		showTitle();
		Object.entries(panels).forEach(([name, panel]) => {
			panel.hidden = !visible(name);
		});
		// only the content changes if another page has been open
		panels[view].classList.toggle("is-replacing", Boolean(PARENTS[view] && PARENTS[view] === PARENTS[previous]));
		document.querySelectorAll("nav [data-nav]").forEach((link) => {
			if (link.dataset.nav === (PARENTS[view] ?? view)) {
				link.setAttribute("aria-current", "page");
			} else {
				link.removeAttribute("aria-current");
			}
		});
		pageLinks.forEach((link) => {
			if (parse(link.pathname).view === view) {
				link.setAttribute("aria-current", "page");
			} else {
				link.removeAttribute("aria-current");
			}
		});
		if (view !== "komoot-tours") {
			komootImport?.closeMap();
		}
		if (hadFocus) {
			// closing a page leads back to its link
			const link = PARENTS[previous] === view && pageLinks.find(({ pathname }) => parse(pathname).view === previous);
			(link || panels[view]).focus({ preventScroll: true });
		}
	}

	/**
	 * Loads the panel of the tours, or other `content`. A form that is sent answers with what is to be shown next. Null if
	 * that failed, the reason is shown in `errorElement`.
	 */
	async function load(url, options = {}, errorElement = errorMessage, content = "#tours-content") {
		try {
			const response = await call(url, { cache: "no-store", ...options });
			if (response.status === 404) {
				throw new Error("Diese Strecke gibt es nicht mehr.");
			}
			if (!response.ok) {
				throw new Error("Das hat nicht geklappt. Bitte die Eingaben prüfen.");
			}
			const page = new DOMParser().parseFromString(await response.text(), "text/html");
			// a new key also changes what is said outside of its page
			NOTICES.forEach((selector) => {
				const notice = page.querySelector(selector);
				if (notice) {
					document.querySelector(selector)?.replaceWith(notice);
				}
			});
			if (page.body.dataset.shares) {
				document.body.dataset.shares = page.body.dataset.shares;
			}
			return {
				url: response.url, path: new URL(response.url).pathname, element: page.querySelector(content),
				satelliteUrl: page.body.dataset.satelliteUrl,
			};
		} catch (error) {
			showError(errorElement, panelMessage(error));
			return null;
		}
	}

	const searchInput = () => panels.tours.querySelector("#tour-search");
	/** The search and the choices next to it, short lists have none. */
	const filterFields = () => [...panels.tours.querySelectorAll("#tour-search, #tour-year, #tour-bike")];

	function rememberList() {
		if (Object.values(LISTS).includes(content) && toursVisible()) {
			listStates[content] = { filter: Object.fromEntries(filterFields().map(({ id, value }) => [id, value])), group, scroll: panels.tours.scrollTop };
		}
	}

	/** The list of the shared tours only exists as long as there are any. */
	const hasShares = () => document.body.dataset.shares === "true";
	const listOfSelected = () => LISTS[fromShared && hasShares() ? "shared" : current.kind];

	function showBackLink() {
		const link = panels.tours.querySelector(".tour-head__back");
		if (link && fromShared) {
			const list = listOfSelected();
			link.setAttribute("href", list);
			link.textContent = `← ${{ [LISTS.shared]: "Geteilt", [LISTS.ridden]: "Gefahren", [LISTS.planned]: "Geplant" }[list]}`;
		}
	}

	function showContent({ path, element }) {
		const hadFocus = panels.tours.contains(document.activeElement);
		document.querySelector("#tours-content").replaceWith(element);
		content = path;
		showBackLink();
		if (hadFocus) {
			// what had the focus is gone
			panels.tours.focus({ preventScroll: true });
		}
	}

	/** Shows at once which list has been chosen, because loading many tours takes a while. */
	function showSkeleton({ path }) {
		const element = document.querySelector("#tours-skeleton").content.firstElementChild.cloneNode(true);
		[...element.querySelectorAll(".switch__option")].find((option) => option.getAttribute("href") === path).setAttribute("aria-current", "page");
		if (!hasShares()) {
			element.querySelector("[data-shared-list]").remove();
		}
		if (path === LISTS.shared) {
			// usually they are few
			element.querySelectorAll("#tour-search, [data-choices]").forEach((field) => field.remove());
		}
		element.querySelectorAll("input, select").forEach((field) => {
			field.disabled = true;
		});
		if (path !== LISTS.ridden) {
			element.querySelectorAll("[data-ridden]").forEach((part) => part.remove());
		}
		showContent({ path: null, element });
		panels.tours.scrollTop = 0;
	}

	/** Has to be called when the panel is visible, otherwise it can not be scrolled. */
	function restoreList() {
		const state = listStates[content];
		filterFields().forEach((field) => {
			field.value = state?.filter[field.id] ?? "";
			if (field.selectedIndex === -1) {
				// the last ride of this year has been deleted
				field.value = "";
			}
		});
		setGroup(state?.group ?? null);
		panels.tours.scrollTop = state?.scroll ?? 0;
	}

	/** Reduces the list to the given rides. */
	function setGroup(paths) {
		const existing = [...panels.tours.querySelectorAll("#tours-content [data-path]")].map(({ dataset }) => dataset.path);
		const left = paths?.filter((path) => existing.includes(path)) ?? [];
		const bar = panels.tours.querySelector("#tour-group");
		const hadGroup = Boolean(group);
		group = bar && left.length > 0 ? left : null;
		if (group || hadGroup) {
			// whoever asks for these rides wants to see them, not only how many there are
			panels.tours.querySelectorAll(".ride-way details").forEach((way) => {
				way.open = Boolean(group);
			});
		}
		if (bar) {
			bar.hidden = !group;
			bar.querySelector("#tour-group-count").textContent = group
				? `${group.length === 1 ? "1 Fahrt" : `${group.length} Fahrten`} auf dieser Strecke` : "";
			filterList();
		}
	}

	/** Hides the tours that do not match the search, the choices or the group, and months without any tour that is left. */
	function filterList() {
		const text = (searchInput()?.value ?? "").trim().toLocaleLowerCase("de");
		const year = panels.tours.querySelector("#tour-year")?.value;
		const bike = panels.tours.querySelector("#tour-bike")?.value;
		const items = [...panels.tours.querySelectorAll("[data-path]")];
		const matching = new Set(items.filter((item) =>
			item.querySelector(".tour-list__name").textContent.toLocaleLowerCase("de").includes(text)
			&& (!bike || item.dataset.bike === bike)
			&& (!year || item.closest("[data-year]")?.dataset.year === year)).map(({ dataset }) => dataset.path));
		items.forEach((item) => {
			item.hidden = !matching.has(item.dataset.path) || Boolean(group && !group.includes(item.dataset.path));
		});
		panels.tours.querySelectorAll(".ride-way").forEach((way) => {
			const count = way.querySelectorAll("[data-path]:not([hidden])").length;
			way.hidden = count === 0;
			// for the duration of the animation
			way.style.setProperty("--rides", count);
			way.querySelector(".ride-way__count").textContent = count === 1 ? "1 Fahrt" : `${count} Fahrten`;
		});
		// the group is a line that was clicked, the others stay to choose another one
		lines.setFilter(text || year || bike ? matching : null);
		panels.tours.querySelectorAll(".ride-month").forEach((month) => {
			month.hidden = !month.querySelector("[data-path]:not([hidden])");
		});
		panels.tours.querySelector("#tour-search-empty").hidden = items.length === 0 || items.some((item) => !item.hidden);
	}

	/** Shows the entries of the tours that are previewed on the map, or all if there are none. */
	function showPreviewed(paths) {
		setGroup(paths.length > 1 ? paths : null);
		const entry = () => panels.tours.querySelector(`[data-path="${paths[0]}"]`);
		// the list may still be loading
		if (paths.length === 0 || !entry()) {
			return;
		}
		if (paths.length > 1) {
			panels.tours.scrollTop = 0;
		} else {
			const way = entry().closest("details");
			if (way) {
				way.open = true;
			}
			const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
			entry().scrollIntoView({ block: "start", behavior: calm ? "auto" : "smooth" });
		}
	}

	/** Shows the selected tour on the map. */
	async function select({ path, selected }, navigation, animate) {
		lines.setSelected(selected ? path : null);
		if (!selected) {
			showTour(null);
			lines.showGroup(group?.[0] ?? null);
			return;
		}
		try {
			const tour = await lines.load(path);
			if (navigation === navigations) {
				showTour(tour, animate, path);
			}
		} catch (error) {
			if (navigation === navigations) {
				showTour(null);
				showError(errorMessage, panelMessage(error));
			}
		}
	}

	/** With `loaded` the panel of the tours has already been loaded. */
	async function open(target, loaded = null) {
		if (target.view === "komoot-tours" && !komootImport?.hasTours()) {
			// the folder is gone, for example after going back
			history.replaceState(null, "", PARENT_PATHS.import);
			target = parse(PARENT_PATHS.import);
		}
		const navigation = ++navigations;
		rememberList();
		const previous = current;
		current = target;
		if (target.view !== "tours" || !target.selected) {
			fromShared = false;
		} else if (previous.kind === "shared") {
			fromShared = true;
		}
		if (target.view !== "help") {
			// before anything else moves the map
			coverage.setHelpVisible(false);
		}
		showImport(null);
		if (target.view === "tours" && toursVisible() && content === contentPath(target)
			&& Boolean(previous.achievements) !== Boolean(target.achievements)) {
			// only what covers the list changes
			showTitle();
			achievements.toggle(Boolean(target.achievements));
			return;
		}
		if (!target.achievements) {
			achievements.toggle(false, { animate: false });
		}
		if (PAGE_CONTENTS[target.view]) {
			// the page appears together with its content
			const next = loaded ?? await loadPage(target.view, target.path);
			if (navigation !== navigations) {
				return;
			}
			failedNavigation = next ? null : navigation;
			showPage(target.view, next?.element);
			openSection(target.section);
			if (target.view === "help") {
				showMapDate();
			}
		} else {
			showPage(null);
		}
		if (target.view !== "tours") {
			lines.hide();
			showTour(null);
			if (target.view === "planner") {
				show("planner");
				planner.open(target.id, target.source);
				return;
			}
			planner.close();
			if (target.view === "tour-settings") {
				preferences.open();
				openHome();
			}
			if (target.view === "import" || PARENTS[target.view] === "import") {
				garminRides?.open();
			}
			closeImportPreview();
			// the link of the page has to be visible
			openSection(PARENTS[target.view] === "import" || target.komoot ? "komoot-import" : target.section);
			show(target.view);
			if (target.view === "help") {
				// the map leaves room for the panel, which has to be visible for that
				coverage.setHelpVisible(true);
			}
			if (target.files) {
				showFiles(target.files, navigation);
			}
			if (target.komoot) {
				komootImport.open(target.komoot);
			}
			showError(importError, target.problem ?? "");
			return;
		}
		showError(errorMessage, "");
		const wasVisible = toursVisible();
		if (!loaded && !target.selected && contentPath(target) !== content) {
			if (!wasVisible) {
				planner.close();
			}
			if (previous.kind !== target.kind) {
				// the map must not show the tours of the other list
				lines.hide();
				showTour(null);
			}
			showSkeleton({ path: contentPath(target) });
			show("tours");
			achievements.showPlaceholder();
		}
		// the panel of a single tour appears together with its content
		const next = loaded ?? await load(contentPath(target));
		if (navigation !== navigations) {
			return;
		}
		failedNavigation = next ? null : navigation;
		if (next && target.kind === "shared" && next.path !== target.path) {
			// nothing is shared any longer
			target = parse(next.path);
			current = target;
			history.replaceState(null, "", target.path);
		}
		if (!toursVisible()) {
			planner.close();
		}
		if (next) {
			showContent(next);
		} else if (!content) {
			document.querySelector("#tours-content .skeleton")?.closest(".group").remove();
		}
		show("tours");
		if (next) {
			restoreList();
			showTours(target, navigation, wasVisible);
		} else {
			lines.setSelected(null);
			showTour(null);
		}
	}

	/** A link can lead to a section of a page, which is closed otherwise. */
	function openSection(id) {
		const section = id ? document.getElementById(id) : null;
		if (section?.matches("details")) {
			section.open = true;
		}
	}

	/** Only the map knows how old its data is. */
	async function showMapDate() {
		const date = await routeMap.dataDate();
		// the page may have been closed in the meantime
		const element = document.querySelector("#map-date");
		if (date && element) {
			element.textContent = date.toReversed().join(".");
		}
	}

	function loadPage(view, url, options) {
		const errorElement = document.querySelector(`#${view}-error`);
		showError(errorElement, "");
		return load(url, options, errorElement, PAGE_CONTENTS[view]);
	}

	/** Only the page of this view keeps something, also what has been typed there would stay, such as a password. */
	function showPage(view, element) {
		Object.entries(PAGE_CONTENTS).forEach(([name, selector]) => {
			const content = document.querySelector(selector);
			const hadFocus = content.contains(document.activeElement);
			if (name === view && element) {
				content.replaceWith(element);
			} else {
				content.replaceChildren();
			}
			if (name === view && hadFocus) {
				panels[name].focus({ preventScroll: true });
			}
		});
	}

	/** Changes something on a page and shows the answer, unless something else has been opened in the meantime. */
	async function updatePage(view, url, options) {
		const navigation = navigations;
		const answer = await loadPage(view, url, options);
		if (!answer) {
			return;
		}
		if (!answer.element) {
			// whoever has deleted the account is no longer signed in
			location.assign(answer.url);
		} else if (answer.satelliteUrl !== document.body.dataset.satelliteUrl) {
			// the map gets its layers only once
			location.reload();
		} else if (navigation === navigations) {
			showPage(view, answer.element);
			panels[view].focus({ preventScroll: true });
			panels[view].querySelector(".message[role]:not([hidden]), .group--result")?.scrollIntoView({ block: "nearest" });
		}
	}

	function closeImportPreview() {
		importPreview.hide();
		showError(importNote, "");
		importForm.hidden = false;
	}

	/** A single route is shown before it is imported. Several ones could not be told apart, they are only listed. */
	async function showFiles(files, navigation) {
		if (files.length > 1) {
			importFiles.choose(files);
			return;
		}
		importForm.reset();
		try {
			const [preview, content] = await Promise.all([previewImport(files[0]), files[0].text()]);
			if (navigation !== navigations) {
				return;
			}
			if (preview.trackCount > 1) {
				importFiles.choose(files);
				showError(importNote, `Die Datei enthält ${preview.trackCount} Strecken. Sie werden einzeln importiert.`);
				return;
			}
			importForm.hidden = true;
			importPreview.show(files[0], preview.bike ?? bikeOf(content), preview);
			showImport(preview);
			panels.import.scrollTop = 0;
			panels.import.focus({ preventScroll: true });
		} catch (error) {
			if (navigation === navigations) {
				showError(importError, panelMessage(error));
			}
		}
	}

	/** Files can be opened from every view. A route that has not been saved is asked for first. */
	function openFiles(files) {
		navigate({ ...parse("/import"), files }, true);
	}

	/** Tours of Komoot are shown with their pictures, and with what has already been imported. A single file has a preview. */
	async function openDropped(dropped, isFolder) {
		const show = (values) => navigate({ ...parse(PARENT_PATHS.import), ...values }, true);
		if (!dropped) {
			show({ problem: "Der Ordner ließ sich nicht lesen." });
			return;
		}
		if (!isFolder && dropped.length === 1) {
			openFiles([dropped[0].file]);
			return;
		}
		const routes = dropped.filter(({ path }) => /\.(gpx|fit|zip)$/i.test(path));
		// an unreadable file is reported by the import
		const komoot = await readKomootFolder(dropped).catch(() => null);
		const onlyKomoot = komoot?.others === 0 && routes.every(({ path }) => /\.gpx$/i.test(path));
		if (komoot?.tours.length > 0 && (isFolder || onlyKomoot)) {
			show({ komoot: dropped });
		} else if (!isFolder) {
			openFiles(dropped.map(({ file }) => file));
		} else if (routes.length > 0) {
			openFiles(routes.map(({ file }) => file));
		} else {
			show({ problem: "In diesem Ordner ist keine GPX-, FIT- oder ZIP-Datei." });
		}
	}

	// others would see where somebody lives
	if (document.body.dataset.demo !== "true") {
		setupFileDrop(document.querySelector("#file-drop"), openDropped);
	}

	function showTours(target, navigation, animate) {
		achievements.update();
		achievements.toggle(Boolean(target.achievements), { animate: false });
		// first the selection, because a selected tour is shown without the others
		select(target, navigation, animate);
		showLines();
		showRelated();
	}

	/** The rides of a tour, or the tours that a ride followed. They take longer than the rest of the page. */
	async function showRelated() {
		const placeholder = panels.tours.querySelector("[data-related]");
		if (!placeholder) {
			return;
		}
		try {
			const response = await call(placeholder.dataset.related, { cache: "no-store" });
			if (!response.ok) {
				throw new Error("Das hat nicht geklappt.");
			}
			const page = new DOMParser().parseFromString(await response.text(), "text/html");
			const element = page.querySelector("details");
			// without an element there are none
			if (element) {
				const hadFocus = placeholder.contains(document.activeElement);
				element.open = placeholder.open;
				placeholder.replaceWith(element);
				if (hadFocus) {
					element.querySelector("summary").focus({ preventScroll: true });
				}
			}
		} catch (error) {
			const hint = placeholder.querySelector(".hint");
			// otherwise it is loaded as soon as Wegelust can be reached again
			if (hint && !error.isTold) {
				hint.textContent = error.message;
			}
		}
	}

	async function showLines() {
		try {
			await lines.show(current.kind);
		} catch (error) {
			showError(errorMessage, panelMessage(error));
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
		const path = `${LISTS.planned}/${savedId}`;
		history.replaceState(null, "", path);
		open(parse(path));
	}

	/** Asks for the name of the tour. If something is pending, the route can be discarded as well. */
	function openDialog() {
		showDialogTexts();
		dialogForm.elements.name.value = planner.name();
		showError(dialogError, "");
		// also the answer if the dialog is closed with the escape key
		dialog.returnValue = "stay";
		dialog.showModal();
	}

	function showDialogTexts() {
		document.querySelector("#leave-title").textContent = (current.id ? "Änderungen speichern" : "Route speichern") + (pending ? "?" : "");
		document.querySelector("#leave-discard").hidden = !pending;
	}

	/**
	 * With `push` the path is added to the history, otherwise the browser has already done that. With `stayOnDiscard` the
	 * planner stays open if the changes are discarded.
	 */
	function navigate(target, push, stayOnDiscard = false) {
		if (target.view === "planner" && target.path === current.path) {
			if (dialog.open) {
				dialog.close("stay");
			}
			return;
		}
		pending = { target, push, stayOnDiscard };
		if (dialog.open) {
			showDialogTexts();
			return;
		}
		if (unsaved()) {
			openDialog();
		} else {
			goToPending();
		}
	}

	dialog.addEventListener("close", () => {
		if (dialog.returnValue === "discard" && pending.stayOnDiscard) {
			// begins anew, or with what has been saved
			planner.open(current.id, current.source);
		} else if (dialog.returnValue === "discard" || (dialog.returnValue === "saved" && pending && pending.target.view !== "tours")) {
			goToPending();
		} else if (dialog.returnValue === "saved") {
			goToSavedTour();
		} else if (location.pathname !== current.path) {
			// the back button has already changed the address
			history.pushState(null, "", current.path);
		}
	});
	document.querySelector("#save").addEventListener("click", () => {
		pending = null;
		openDialog();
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
			// the dialog covers what is told next to the navigation
			showError(dialogError, error.message);
		} finally {
			button.disabled = false;
		}
	});

	function tourSaved(id) {
		savedId = id;
		dialog.close("saved");
	}

	document.addEventListener("click", (event) => {
		const link = event.target.closest("a[href]");
		if (!link || event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey
			|| event.altKey || link.origin !== location.origin) {
			return;
		}
		// the link of an open page closes it
		const opened = pageLinks.includes(link) && parse(link.pathname).view === current.view;
		const target = parse(opened ? PARENT_PATHS[PARENTS[current.view]] : link.pathname);
		if (target) {
			event.preventDefault();
			navigate({ ...target, section: link.hash.slice(1) }, true, link.id === "cancel");
		}
	});
	window.addEventListener("popstate", () => {
		const target = parse(location.pathname);
		if (target) {
			navigate({ ...target, section: location.hash.slice(1) }, false);
		}
	});
	window.addEventListener("beforeunload", (event) => {
		if (unsaved() && !isEnded()) {
			event.preventDefault();
		}
	});

	panels.tours.addEventListener("input", ({ target }) => filterFields().includes(target) && filterList());
	panels.tours.addEventListener("click", ({ target }) => {
		if (target.closest("#tour-group-clear")) {
			lines.closePreview();
		}
	});
	/** Closes the page next to a panel, also while typing. */
	document.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && !event.defaultPrevented && !dialog.open && PARENTS[current.view]
			&& !document.querySelector(":popover-open")) {
			event.preventDefault();
			navigate(parse(PARENT_PATHS[PARENTS[current.view]]), true);
		}
	});
	/** Leaves one thing after the other: the selected climb or pause, the tour, the choice between lines, the preview. */
	document.addEventListener("keydown", (event) => {
		if (event.key !== "Escape" || event.defaultPrevented || document.querySelector("dialog[open]") || !toursVisible() || event.target.matches("input")) {
			return;
		}
		if (current.achievements) {
			navigate(parse(LISTS.ridden), true);
		} else if (!current.selected) {
			if (!lines.closeChoice()) {
				lines.closePreview();
			}
		} else if (!deselectPlace()) {
			navigate(parse(listOfSelected()), true);
		}
	});

	setupTourEdit(panels.tours);

	/** Sends a form and shows the answer, unless something else has been opened in the meantime. */
	async function sendForm(form, body, errorElement, replaceHistory) {
		const navigation = navigations;
		const buttons = [...form.querySelectorAll("[type=submit]")];
		buttons.forEach((button) => {
			button.disabled = true;
		});
		showError(errorElement, "");
		const answer = await load(form.action, { method: "POST", body }, errorElement);
		buttons.forEach((button) => {
			button.disabled = false;
		});
		if (!answer) {
			return false;
		}
		recordingsChanged();
		if (navigation === navigations) {
			if (replaceHistory || answer.path === location.pathname) {
				history.replaceState(null, "", answer.path);
			} else {
				history.pushState(null, "", answer.path);
			}
			open(parse(answer.path), answer);
		}
		return true;
	}

	panels.tours.addEventListener("submit", (event) => {
		event.preventDefault();
		const form = event.target;
		if (!form.dataset.confirm || confirm(form.dataset.confirm)) {
			// a deleted tour can not be opened again with the back button
			sendForm(form, new FormData(form), errorMessage, Boolean(form.dataset.confirm));
		}
	});

	Object.keys(PAGE_CONTENTS).forEach((view) => panels[view].addEventListener("submit", async (event) => {
		const form = event.target;
		if (form.method !== "post") {
			// for the passkeys
			return;
		}
		event.preventDefault();
		const button = form.querySelector("[type=submit]");
		button.disabled = true;
		await updatePage(view, form.action, { method: "POST", body: new URLSearchParams(new FormData(form)) });
		button.disabled = false;
	}));
	document.addEventListener("passkey-done", (event) => {
		event.preventDefault();
		updatePage("account", `${ACCOUNT}?eingerichtet`);
	});

	/** The answer is the imported tour, or a list that tells what has been imported. */
	panels.import.addEventListener("submit", async (event) => {
		event.preventDefault();
		const form = event.target;
		// what is new has to be visible
		Object.values(LISTS).forEach((list) => delete listStates[list]);
		if (form === previewForm) {
			// the file is not kept, so there is no preview to go back to
			sendForm(form, importPreview.body(event.submitter.value), importError, true);
		} else if (await sendForm(form, importFiles.body(), importError, false)) {
			form.reset();
		}
	});

	watchReachability((problem) => {
		if (problem) {
			return;
		}
		if (failedNavigation === navigations) {
			open(current);
		} else {
			showRelated();
		}
	});

	if (toursVisible()) {
		setGroup(null);
		showTours(current, ++navigations, false);
	} else {
		const content = PAGE_CONTENTS[current.view];
		open({ ...current, section: location.hash.slice(1) }, content ? { element: document.querySelector(content) } : null);
	}

	return { plannerVisible: () => document.body.dataset.view === "planner" };
}
