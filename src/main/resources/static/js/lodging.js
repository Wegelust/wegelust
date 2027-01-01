import { element } from "./dom.js";
import { bestInTown, bikeFriendlyFirst, iconOf } from "./pois.js";
import { createSidePanel } from "./side-panel.js";
import { makeMovable } from "./stop-handle.js";

/** So many lodgings are offered for the night, the closest ones to it along the route. */
const MAX_OFFERED = 8;
/** Further before or after the night there are only some if there are no closer ones, in meters. */
const NEAR_METERS = 10_000;
const ANY_ICON = "🛏️";

/**
 * The lodgings near the night, in the order of the route: those that suit cyclists and the closest others. If there is none near
 * it, one in the last town before and one in the first town after it. `found` has to be in the order of the route.
 */
function offersFor(found, meters) {
	const away = ({ distanceFromStart }) => Math.abs(distanceFromStart - meters);
	const near = found.filter((poi) => away(poi) <= NEAR_METERS);
	if (near.length === 0) {
		return {
			isNear: false,
			offers: [
				bestInTown(found.filter((poi) => poi.distanceFromStart < meters).reverse(), away),
				bestInTown(found.filter((poi) => poi.distanceFromStart > meters), away),
			].filter(Boolean),
		};
	}
	const closest = new Set(near.toSorted(bikeFriendlyFirst(away)).slice(0, MAX_OFFERED));
	return { isNear: true, offers: near.filter((poi) => closest.has(poi)) };
}

/**
 * The lodgings for a night on the planned route. A switch looks for them, and the night can be moved along a line that is as long
 * as the route. `onChange` receives the types to look for, or null if none are wanted, and a function that has to be called with
 * all that were found along the route. `onShow` receives those that are offered, and `onDrop` the same after the night was dragged.
 */
export function createLodging({ onChange, onShow, onDrop }) {
	const block = document.querySelector("#lodging-block");
	const section = document.querySelector("#lodging");
	const enabled = document.querySelector("#lodging-switch");
	const typeInputs = [...section.querySelectorAll("[name=types]")];
	const openButton = document.querySelector("#lodging-open");
	const openLabel = document.querySelector("#lodging-open-label");
	const count = document.querySelector("#lodging-count");
	const sidePanel = createSidePanel(document.querySelector("#lodging-panel"), openButton);
	const title = document.querySelector("#lodging-title");
	const far = document.querySelector("#lodging-far");
	const hint = document.querySelector("#lodging-hint");
	const line = document.querySelector("#lodging-line");
	const lineEnd = document.querySelector("#lodging-line-end");
	const range = element("span", "stop-line__range");
	const handle = element("button", "stop-line__stop");

	/** Length of the route in kilometers, 0 without one. */
	let length = 0;
	let visible = true;
	/** Where the night is, or null until the user has moved it. Then it is in the middle of the route. */
	let night = null;
	/** All lodgings along the route. */
	let found = [];
	let offered = [];

	const chosenTypes = () => typeInputs.filter(({ checked }) => checked).map(({ value }) => value);
	const end = () => Math.max(1, Math.round(length));
	/** A shorter route does not change the night, because it may become longer again. */
	const km = () => Math.min(night ?? Math.round(length / 2), end());
	const share = (kilometers) => `${(100 * Math.min(Math.max(kilometers / end(), 0), 1)).toFixed(2)}%`;

	function notify() {
		onChange(enabled.checked && visible ? chosenTypes() : null, setFound);
	}

	/** Whoever changes the settings wants them to apply. */
	function apply() {
		if (!enabled.checked) {
			enabled.checked = true;
			notify();
		}
	}

	/** Each lodging is a dot, so that it is visible where there are any. */
	function renderLine() {
		const places = found.map(({ distanceFromStart }) => {
			const dot = element("span", "stop-line__place");
			dot.style.setProperty("--position", share(distanceFromStart / 1000));
			return dot;
		});
		line.replaceChildren(range, ...places, handle);
		lineEnd.textContent = `${end()} km`;
		const types = chosenTypes();
		handle.textContent = types.length === 1 ? iconOf({ type: types[0] }) : ANY_ICON;
		handle.setAttribute("aria-valuemax", end());
	}

	function renderNight() {
		const position = km();
		const { isNear, offers } = offersFor(found, position * 1000);
		handle.style.setProperty("--position", share(position));
		handle.dataset.km = `km ${position}`;
		handle.setAttribute("aria-valuenow", position);
		handle.setAttribute("aria-valuetext", `Kilometer ${position}`);
		const ends = [position, ...offers.map(({ distanceFromStart }) => distanceFromStart / 1000)];
		range.style.setProperty("--from", share(Math.min(...ends)));
		range.style.setProperty("--to", share(Math.max(...ends)));

		openLabel.textContent = `Um km ${position}`;
		title.textContent = `Übernachtung um km ${position}`;
		count.textContent = offers.length;
		const isFar = offers.length > 0 && !isNear;
		far.hidden = !isFar;
		far.textContent = `Um km ${position} gibt es nichts. ${offers.length > 1 ? "Das sind die nächsten davor und danach." : "Am nächsten ist diese Unterkunft."}`;
		hint.textContent = isFar ? far.textContent : "Verschiebe die Nacht. Jeder Punkt ist eine Unterkunft bis 2 km neben der Route.";
		sidePanel.setAvailable(offers.length > 0);
		// the map and the lists only change if the night has reached other lodgings
		if (offers.length !== offered.length || offers.some((poi, index) => poi !== offered[index])) {
			offered = offers;
			onShow(offers);
		}
	}

	function render() {
		renderLine();
		renderNight();
	}

	function setFound(pois) {
		found = pois;
		render();
	}

	handle.type = "button";
	handle.setAttribute("role", "slider");
	handle.setAttribute("aria-label", "Nacht");
	handle.setAttribute("aria-valuemin", 0);
	makeMovable(handle, line, {
		length: end, position: km,
		onMove(kilometers) {
			night = Math.min(Math.max(Math.round(kilometers), 0), end());
			renderNight();
		},
		onStep: apply,
		onDrop() {
			apply();
			if (offered.length > 0) {
				onDrop(offered);
			}
		},
	});

	// without the button next to it nothing would tell where the panel belongs to
	section.addEventListener("toggle", () => {
		if (!section.open) {
			sidePanel.close();
		}
	});
	enabled.addEventListener("change", notify);
	section.querySelector(".pois__types").addEventListener("change", () => {
		enabled.checked = true;
		notify();
		renderLine();
	});

	/** Closed and switched off, with all kinds and the night in the middle. */
	function reset() {
		night = null;
		section.open = false;
		enabled.checked = false;
		typeInputs.forEach((input) => {
			input.checked = true;
		});
		notify();
	}

	block.hidden = true;
	reset();

	return {
		/** Whether there can be a night to look for. The block is only there with a route. */
		setVisible(newVisible) {
			if (newVisible !== visible) {
				visible = newVisible;
				notify();
			}
			block.hidden = !visible || length === 0;
			if (block.hidden) {
				sidePanel.close();
			}
		},
		/** The length of the route in meters, 0 without one. */
		setLength(meters) {
			length = meters / 1000;
			this.setVisible(visible);
			render();
		},
		/** For another route. Nothing of it is remembered, because most routes have no night. */
		reset,
	};
}
