import { findAlternatives, stopSearch } from "./api.js";
import { SUGGESTION_COLORS, token } from "./colors.js";
import { element } from "./dom.js";
import { commonRange, createElevationPreview } from "./elevation-preview.js";
import { formatAscent, formatKilometers } from "./format.js";
import { cumulativeDistances, part } from "./line.js";
import { createNovelty } from "./novelty.js";
import { panelMessage } from "./reachability.js";
import { createResultList } from "./result-list.js";
import { createSearchAnimation } from "./search-animation.js";
import { createSidePanel } from "./side-panel.js";
import { MIN_UNPAVED, createSurfacesPreview, createWays, sectionsWith, trailsOf, trailsWith, unpavedMeters } from "./surfaces.js";

const percent = new Intl.NumberFormat("de-DE", { style: "percent", maximumFractionDigits: 0 });
/** Those that look different from the route. */
const COLORS = [3, 1, 4].map((index) => SUGGESTION_COLORS[index]);
const PREVIOUS_COLOR = token("--color-text-muted");
/** Less is not worth telling, in meters. */
const SAME_LENGTH = 50;
/** The server does not look for shorter ones, in meters. */
const MIN_LENGTH = 1000;

const signed = (value, format) => `${value < 0 ? "−" : "+"}${format(Math.abs(value))}`;

function describeDifference({ moreMeters, moreAscent }) {
	const length = Math.abs(moreMeters) < SAME_LENGTH ? "gleich lang" : signed(moreMeters, formatKilometers);
	return [length, ...(Math.abs(moreAscent) < 1 ? [] : [signed(moreAscent, formatAscent)])].join(", ");
}

/**
 * Suggests other ways for the planned route, in the block "Neues entdecken" of the panel, or for a section of it, with the dice
 * above the elevation profile. A section of a trip can also become a day, with the button next to the dice. They are lines on the map and a list in a panel next to it at the same time, one of them is selected.
 * `onApply` receives the one that should become a part of the route. `onClear` is called when the section should not be
 * selected any longer, `onOpenDay` when the form for the day is opened, and `onChange` whenever `isComparing` or `isHolding` has changed.
 * `searchStatus` tells when a search has to wait. `detailsOf` returns what else is worth telling about one of them.
 */
export function createAlternatives(routeMap, searchStatus, { onApply, onClear, onChange, onOpenDay, detailsOf }) {
	const block = document.querySelector("#suggestions");
	const content = document.querySelector("#alternatives");
	const form = document.querySelector("#alternative-form");
	const button = form.querySelector("[type=submit]");
	const buttonText = document.querySelector("#alternative-submit");
	const missing = document.querySelector("#alternative-missing");
	const status = document.querySelector("#alternative-status");
	/** What is above the selected section: the dice and for a trip the day, each of them opens its form. */
	const sectionTool = document.querySelector("#section-dice");
	const sectionButtons = document.querySelector("#section-buttons");
	const sectionDice = document.querySelector("#section-dice-open");
	const sectionDay = document.querySelector("#section-day-open");
	const dayForm = document.querySelector("#section-day-form");
	const sectionForm = document.querySelector("#section-dice-form");
	const sectionButton = sectionForm.querySelector("[type=submit]");
	const sectionButtonText = document.querySelector("#section-dice-submit");
	const sectionStatus = document.querySelector("#section-dice-status");
	const sectionSlider = document.querySelector("#section-dice-novelty");
	const sectionNovelty = createNovelty(sectionSlider);
	const share = document.querySelector("#route-novelty");
	const novelty = createNovelty(document.querySelector("#alternative-novelty"));
	const count = document.querySelector("#alternative-count");
	const openButton = document.querySelector("#alternative-open");
	const sidePanel = createSidePanel(document.querySelector("#alternative-panel"), openButton,
		() => (section ? sectionDice : openButton));
	/** Stays at the bottom of the panel and covers what is below it. */
	const foot = document.querySelector("#plan-actions");
	const animation = createSearchAnimation(routeMap);
	const results = createResultList(routeMap, document.querySelector("#alternative-list"), {
		isActive: () => active, draw: drawLines, onSelect() {
			// it can only be applied there
			if (results.selected() !== null) {
				sidePanel.open();
			}
		}, applyText: "Übernehmen",
	});

	/** What is planned: its `waypoints`, `mode` and `profile`. Null if there can not be alternatives. */
	let plan = null;
	let route = null;
	let active = false;
	/** Whether the route belongs to the plan. Otherwise it is still being calculated. */
	let ready = false;
	/** The selected part of the route with the distances `from` and `to`, or null for all of it. */
	let section = null;
	let alternatives = [];
	let search = null;
	/** Stops telling that the search has to wait. */
	let endStatus = () => {};

	/** Whether the lines belong to the map already, and clicks on it to them. */
	let wasComparing = false;
	let wasHolding = false;

	const length = () => route?.distances.at(-1) ?? 0;
	/** What the alternatives are for. */
	const range = () => section ?? { from: 0, to: length() };
	const canSearch = () => ready && length() >= MIN_LENGTH;

	const isComparing = () => active && alternatives.length > 0;

	const isFormOpen = () => !sectionForm.hidden || !dayForm.hidden;

	const isHolding = () => isComparing() || (active && search !== null) || isFormOpen();

	function notify() {
		if (isComparing() !== wasComparing || isHolding() !== wasHolding) {
			wasComparing = isComparing();
			wasHolding = isHolding();
			onChange();
		}
	}

	const previousLine = () => part(route, range().from, range().to);

	function drawLines() {
		// the round trips use the same lines
		if (!active) {
			return;
		}
		routeMap.setSuggestions(!isComparing() ? [] : [
			// not one of the results
			{ coordinates: previousLine(), color: PREVIOUS_COLOR, order: -10, highlighted: true, dimmed: false, index: null },
			...alternatives.map(({ coordinates, color }, index) => ({
				coordinates, color, index, order: results.order(index), highlighted: results.isEmphasized(index), dimmed: false,
			})),
		]);
	}

	function showStatus(message, isError = false) {
		for (const box of [status, sectionStatus]) {
			// only where the search has been started
			const text = (box === sectionStatus) === (section !== null) ? message : "";
			box.textContent = text;
			box.classList.toggle("message--error", isError);
			box.hidden = !text;
		}
		// it may have been closed during the search
		if (message && section) {
			openForm(sectionForm);
		}
	}

	function showPanel() {
		count.textContent = alternatives.length;
		sidePanel.setAvailable(isComparing());
	}

	function showForm() {
		missing.hidden = (plan?.waypoints.length ?? 0) >= 2;
		const forms = [[button, buttonText, section === null], [sectionButton, sectionButtonText, section !== null]];
		for (const [submit, text, isCurrent] of forms) {
			const again = isCurrent && alternatives.length > 0;
			text.textContent = isCurrent && search ? (section ? "Sucht Wege …" : "Sucht andere Wege …") : again ? "Noch einmal würfeln" : "Würfeln";
			submit.classList.toggle("button--outline", again);
			submit.disabled = (isCurrent && search !== null) || !canSearch();
		}
	}

	/** One of the forms takes the place of the buttons, or with null they are back. */
	function openForm(form) {
		const focused = sectionTool.contains(document.activeElement);
		const opener = dayForm.hidden ? sectionDice : sectionDay;
		sectionForm.hidden = form !== sectionForm;
		dayForm.hidden = form !== dayForm;
		sectionButtons.hidden = form !== null;
		if (focused) {
			(form === null ? opener : form === dayForm ? dayForm : sectionSlider).focus();
		}
		notify();
	}

	/** The search continues while the block is closed, but then it must not cover the map. */
	function showSearch() {
		if (active && search) {
			const line = previousLine();
			const [from, to] = [line[0], line.at(-1)].map(([lon, lat]) => ({ lon, lat }));
			const isLoop = !section && plan.mode === "ROUND_TRIP";
			animation.start(from, length(), isLoop ? null : to);
		} else {
			animation.stop();
		}
	}

	function clear() {
		endStatus();
		if (search) {
			search.abort();
			search = null;
			// the server would only finish something nobody waits for
			stopSearch().catch(() => {});
		}
		if (alternatives.length > 0) {
			// the list below the pointer disappears without an event
			routeMap.setSections([]);
		}
		alternatives = [];
		showSearch();
		showStatus("");
		showForm();
		results.clear();
		showPanel();
		drawLines();
		notify();
	}

	function update() {
		const wasActive = active;
		// a trip does not have the block
		active = plan !== null && ((block.open && plan.mode !== "MULTI_DAY") || section !== null);
		if (active) {
			novelty.update();
			sectionNovelty.update();
		} else if (wasActive) {
			results.endHover();
			routeMap.setSuggestions([]);
		}
		drawLines();
		showPanel();
		showSearch();
		notify();
	}

	function createResult(alternative, range) {
		const { riddenShare, color } = alternative;
		const unpaved = unpavedMeters(alternative);
		return {
			color,
			title: [element("span", "suggestions__figures", describeDifference(alternative))],
			preview: [createElevationPreview(alternative, range), ...createSurfacesPreview(alternative)].filter(Boolean),
			details: [
				...(riddenShare === null ? [] : [[`${percent.format(1 - riddenShare)} neu`, false]]),
				// others look for it
				...(plan.profile.startsWith("ROAD") && unpaved >= MIN_UNPAVED ? [[`${formatKilometers(unpaved)} unbefestigt`, false]] : []),
				...detailsOf(alternative),
			],
			// only on the map, the elevation profile still shows the previous way
			more: createWays(alternative, (surface) => routeMap.setSections(sectionsWith(alternative, surface)),
				(trail) => routeMap.setSections(trailsWith(alternative, trail))),
			onApply: () => onApply(alternative),
		};
	}

	/** For the section, or for the whole route if there is none. */
	async function startSearch() {
		if (!canSearch() || search) {
			return;
		}
		clear();
		const { from, to } = range();
		const current = new AbortController();
		search = current;
		showForm();
		routeMap.fit(previousLine(), { animate: true });
		showSearch();
		notify();
		endStatus = searchStatus.follow(current.signal, clear);
		try {
			const result = await findAlternatives({
				...plan, fromMeters: Math.floor(from), toMeters: Math.ceil(to), ways: novelty.ways(),
			}, current.signal);
			if (current.signal.aborted) {
				return;
			}
			alternatives = result.alternatives.map((alternative, index) => ({
				...alternative, color: COLORS[index], distances: cumulativeDistances(alternative.coordinates),
				trails: plan.profile.startsWith("MTB") ? trailsOf(alternative) : [],
			}));
			const heights = commonRange(alternatives);
			results.show(alternatives.map((alternative) => createResult(alternative, heights)));
			if (alternatives.length === 0) {
				showStatus(`Hier gibt es keine anderen guten Wege. Versuche es ${section ? "mit einem längeren Abschnitt" : "noch einmal"}.`);
			} else {
				if (section) {
					openForm(null);
				}
				showPanel();
				results.select(0);
				if (active) {
					showAll();
				}
			}
		} catch (error) {
			if (error.name !== "AbortError") {
				showStatus(panelMessage(error), true);
			}
		} finally {
			if (search === current) {
				endStatus();
				search = null;
				showSearch();
				showForm();
				notify();
			}
		}
	}

	form.addEventListener("submit", (event) => {
		event.preventDefault();
		// also ends a search for the section
		if (section) {
			onClear();
		}
		startSearch();
	});
	sectionForm.addEventListener("submit", (event) => {
		event.preventDefault();
		startSearch();
	});
	sectionDice.addEventListener("click", () => {
		sectionNovelty.update();
		openForm(sectionForm);
		if (isComparing()) {
			sidePanel.open();
		}
	});
	sectionDay.addEventListener("click", () => {
		onOpenDay();
		openForm(dayForm);
	});
	// both may be visible
	sectionSlider.addEventListener("change", () => novelty.update());
	document.querySelector("#alternative-novelty").addEventListener("change", () => sectionNovelty.update());
	// first the form, then the selection
	document.addEventListener("keydown", (event) => {
		if (event.key !== "Escape" || event.defaultPrevented || sectionTool.hidden || document.querySelector("dialog[open], :popover-open, .is-sorting")) {
			return;
		}
		event.preventDefault();
		if (isFormOpen()) {
			openForm(null);
		} else {
			onClear();
		}
	});

	async function revealForm() {
		// the block may still be opening
		await Promise.allSettled(block.getAnimations({ subtree: true }).map(({ finished }) => finished));
		form.style.scrollMarginBottom = `${foot.offsetHeight + 12}px`;
		form.scrollIntoView({ block: "nearest" });
	}

	/** They may reach further than the previous way. */
	function showAll() {
		routeMap.fit([...previousLine(), ...alternatives.flatMap(({ coordinates }) => coordinates)], { animate: true });
	}

	block.addEventListener("toggle", () => {
		update();
		if (active && block.open && alternatives.length === 0) {
			revealForm();
		}
	});
	showForm();

	return {
		/** Shows the block for what is planned. `isReady` tells that the route belongs to it already. Null if there can not be alternatives. */
		show(newPlan, newRoute, isReady = false) {
			ready = isReady;
			plan = newPlan;
			route = newRoute;
			section = null;
			sectionTool.hidden = true;
			sectionDay.hidden = plan?.mode !== "MULTI_DAY";
			openForm(null);
			content.hidden = plan === null;
			clear();
			share.hidden = plan === null || typeof route?.riddenShare !== "number";
			if (!share.hidden) {
				share.textContent = `${percent.format(1 - route.riddenShare)} neu für dich`;
			}
			update();
		},
		/**
		 * Selects a part of the route, or all of it with null. Alternatives for another one do not belong to it. The dice
		 * appears once the selection `isFinal`.
		 */
		setSection(newSection, isFinal = true) {
			section = newSection;
			sectionTool.hidden = !section || !isFinal;
			if (sectionTool.hidden) {
				openForm(null);
			}
			if (search || alternatives.length > 0 || !status.hidden || !sectionStatus.hidden) {
				clear();
			} else {
				showForm();
			}
			update();
		},
		/** Moves the dice to the center of the section, in pixels from the left of the elevation profile. */
		placeSection: (center) => sectionTool.style.setProperty("--section-center", `${center}px`),
		/** Whether the previous way is a line among others. */
		isComparing,
		/** Whether a click on the map belongs to the alternatives instead of adding a waypoint. */
		isHolding,
		clickMap({ point }) {
			const index = results.at(point);
			// like other boxes above the map
			if (index === null && !search && isFormOpen()) {
				openForm(null);
				return;
			}
			if (index !== null && index !== results.selected()) {
				results.select(index);
			}
		},
	};
}
