import { findAlternatives, stopSearch } from "./api.js";
import { SUGGESTION_COLORS, token } from "./colors.js";
import { element } from "./dom.js";
import { commonRange, createElevationPreview } from "./elevation-preview.js";
import { formatAscent, formatKilometers } from "./format.js";
import { cumulativeDistances, part } from "./line.js";
import { createNovelty } from "./novelty.js";
import { createResultList } from "./result-list.js";
import { createSearchAnimation } from "./search-animation.js";
import { createSidePanel } from "./side-panel.js";
import { MIN_UNPAVED, createSurfacesPreview, createWays, sectionsWith, trailsOf, trailsWith, unpavedMeters } from "./surfaces.js";

const percent = new Intl.NumberFormat("de-DE", { style: "percent", maximumFractionDigits: 0 });
/** Those that look different from the route. */
const COLORS = [3, 1, 4].map((index) => SUGGESTION_COLORS[index]);
const PREVIOUS_COLOR = token("--color-text-muted");
/** Shorter sections need a decimal place. */
const MIN_ROUNDED = 10_000;
/** Less is not worth telling, in meters. */
const SAME_LENGTH = 50;
/** The server does not look for shorter ones, in meters. */
const MIN_LENGTH = 1000;

const kilometers = new Intl.NumberFormat("de-DE", { minimumFractionDigits: 1, maximumFractionDigits: 1 });

function describeSection({ from, to }) {
	const format = (meters) => (to - from < MIN_ROUNDED ? kilometers.format(meters / 1000) : Math.round(meters / 1000));
	return `Abschnitt km ${format(from)} bis ${format(to)}`;
}

const signed = (value, format) => `${value < 0 ? "−" : "+"}${format(Math.abs(value))}`;

function describeDifference({ moreMeters, moreAscent }) {
	const length = Math.abs(moreMeters) < SAME_LENGTH ? "gleich lang" : signed(moreMeters, formatKilometers);
	return [length, ...(Math.abs(moreAscent) < 1 ? [] : [signed(moreAscent, formatAscent)])].join(", ");
}

/**
 * Suggests other ways for the planned route or a section of it, in the block "Neues entdecken" of the panel. They are lines on the
 * map and a list in a panel next to it at the same time, one of them is selected.
 * `onApply` receives the one that should become a part of the route. `onClear` is called when the section should not be
 * selected any longer, and `onChange` whenever `isComparing` or `isHolding` has changed.
 * `searchStatus` tells when a search has to wait.
 */
export function createAlternatives(routeMap, searchStatus, { onApply, onClear, onChange }) {
	const block = document.querySelector("#suggestions");
	const content = document.querySelector("#alternatives");
	const form = document.querySelector("#alternative-form");
	const button = form.querySelector("[type=submit]");
	const buttonText = document.querySelector("#alternative-submit");
	const sectionText = document.querySelector("#alternative-section");
	const sectionHint = document.querySelector("#alternative-hint");
	const clearButton = document.querySelector("#alternative-clear");
	const status = document.querySelector("#alternative-status");
	const share = document.querySelector("#route-novelty");
	const novelty = createNovelty(document.querySelector("#alternative-novelty"));
	const count = document.querySelector("#alternative-count");
	const sidePanel = createSidePanel(document.querySelector("#alternative-panel"), document.querySelector("#alternative-open"));
	/** Stays at the bottom of the panel and covers what is below it. */
	const foot = document.querySelector("#summary");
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

	const isHolding = () => isComparing() || (active && search !== null);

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
		status.textContent = message;
		status.classList.toggle("message--error", isError);
		status.hidden = !message;
	}

	function showPanel() {
		count.textContent = alternatives.length;
		sidePanel.setAvailable(isComparing());
	}

	function showForm() {
		const again = alternatives.length > 0;
		sectionText.textContent = section ? describeSection(section)
			: (plan?.waypoints.length ?? 0) < 2 ? "Setze zuerst Start und Ziel" : "Ganze Strecke";
		clearButton.hidden = !section;
		sectionHint.hidden = section !== null || !canSearch();
		buttonText.textContent = search ? "Sucht andere Wege …" : again ? "Noch einmal würfeln" : "Würfeln";
		button.classList.toggle("button--outline", again);
		button.disabled = search !== null || !canSearch();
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
		active = plan !== null && block.open;
		if (active) {
			novelty.update();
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
			],
			// only on the map, the elevation profile still shows the previous way
			more: createWays(alternative, (surface) => routeMap.setSections(sectionsWith(alternative, surface)),
				(trail) => routeMap.setSections(trailsWith(alternative, trail))),
			onApply: () => onApply(alternative),
		};
	}

	form.addEventListener("submit", async (event) => {
		event.preventDefault();
		if (!canSearch() || search) {
			return;
		}
		clear();
		const { from, to } = range();
		const current = new AbortController();
		search = current;
		showForm();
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
				showPanel();
				results.select(0);
				if (active) {
					showAll();
				}
			}
		} catch (error) {
			if (error.name !== "AbortError") {
				showStatus(error.message, true);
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
	});

	async function revealForm() {
		// the block may still be opening
		await Promise.allSettled(block.getAnimations({ subtree: true }).map(({ finished }) => finished));
		form.style.scrollMarginBottom = `${foot.offsetHeight + 12}px`;
		form.scrollIntoView({ block: "nearest" });
	}

	/** The map only moves if one of the ways is not visible. */
	function showAll() {
		const points = [...previousLine(), ...alternatives.flatMap(({ coordinates }) => coordinates)];
		if (!points.every((point) => routeMap.isVisible(point))) {
			routeMap.fit(points, { animate: true });
		}
	}

	clearButton.addEventListener("click", onClear);
	block.addEventListener("toggle", () => {
		update();
		if (active && alternatives.length === 0) {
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
			content.hidden = plan === null;
			clear();
			share.hidden = plan === null || typeof route?.riddenShare !== "number";
			if (!share.hidden) {
				share.textContent = `${percent.format(1 - route.riddenShare)} neu für dich`;
			}
			update();
		},
		/** Selects a part of the route, or all of it with null. Alternatives for another one do not belong to it. */
		setSection(newSection) {
			section = newSection;
			if (search || alternatives.length > 0 || !status.hidden) {
				clear();
			} else {
				showForm();
			}
		},
		/** Opens the block, so that the search can be started. */
		open() {
			block.open = true;
			revealForm();
		},
		/** Whether the previous way is a line among others. */
		isComparing,
		/** Whether a click on the map belongs to the alternatives instead of adding a waypoint. */
		isHolding,
		clickMap({ point }) {
			const index = results.at(point);
			if (index !== null && index !== results.selected()) {
				results.select(index);
			}
		},
	};
}
