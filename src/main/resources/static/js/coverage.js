import { loadCoveredArea } from "./api.js";
import { panelMessage, watchReachability } from "./reachability.js";

/**
 * While its block in the help is open, the map shows for which areas there are places. Afterwards it returns to what it has
 * shown before.
 */
export function setupCoverage(routeMap) {
	const block = document.querySelector("#coverage");
	const list = document.querySelector("#coverage-regions");
	const note = document.querySelector("#coverage-none");
	const error = document.querySelector("#coverage-error");
	const key = document.querySelector("#coverage-key");
	let helpVisible = false;
	/** What the map has shown before, null while the areas are not shown. */
	let before = null;
	/** Counts changes, to ignore answers that are no longer needed. */
	let changes = 0;
	let isMissing = false;

	const show = (corners) => routeMap.fit(corners, { animate: !matchMedia("(prefers-reduced-motion: reduce)").matches });
	const cornersOf = ({ bounds: [west, south, east, north] }) => [[west, south], [east, north]];

	function createRow(region) {
		const row = document.createElement("li");
		row.className = "rows__item coverage__region";
		const name = document.createElement("strong");
		name.textContent = region.name;
		const button = document.createElement("button");
		button.type = "button";
		button.className = "button button--quiet";
		button.textContent = "Zeigen";
		button.setAttribute("aria-label", `${region.name} auf der Karte zeigen`);
		button.addEventListener("click", () => show(cornersOf(region)));
		row.append(name, button);
		return row;
	}

	async function open() {
		const change = ++changes;
		error.hidden = true;
		isMissing = false;
		try {
			const { regions, area } = await loadCoveredArea();
			if (change !== changes) {
				return;
			}
			list.replaceChildren(...regions.map(createRow));
			note.hidden = regions.length > 0;
			if (regions.length === 0) {
				return;
			}
			before = { center: routeMap.map.getCenter(), zoom: routeMap.map.getZoom() };
			key.hidden = false;
			routeMap.setCoveredArea(area);
			show(regions.flatMap(cornersOf));
		} catch (problem) {
			if (change === changes) {
				isMissing = true;
				error.textContent = panelMessage(problem);
				error.hidden = !error.textContent;
			}
		}
	}

	function close() {
		changes++;
		if (before) {
			key.hidden = true;
			routeMap.setCoveredArea(null);
			routeMap.returnTo(before);
			before = null;
		}
	}

	let active = false;
	function update() {
		const next = helpVisible && block.open;
		if (next !== active) {
			active = next;
			(active ? open : close)();
		}
	}

	block.addEventListener("toggle", update);
	watchReachability((problem) => {
		if (!problem && active && isMissing) {
			open();
		}
	});

	return {
		/** Whether the help is open, its blocks stay as they are when it is closed. */
		setHelpVisible(visible) {
			helpVisible = visible;
			update();
		},
	};
}
