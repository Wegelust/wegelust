import { element } from "./dom.js";
import { formatReach, iconOf } from "./pois.js";
import { createSidePanel } from "./side-panel.js";
import { makeMovable } from "./stop-handle.js";

const ANY_ICON = "🛏️";

/**
 * The lodgings for a night on the planned route. A switch looks for them, and the night can be moved along a line that is as long
 * as the route. `onChange` receives the types to look for, or null if none are wanted, and a function that has to be called with
 * what was found along the route. `onShow` receives those that are offered, and `onDrop` the same after the night was dragged.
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
	/** What is offered for a night from a kilometer on, in the order of the route. */
	let offers = [];
	/** How far away from the route was searched, or null if it was not. */
	let reach = null;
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
		const { near: isNear, pois: current } = offers.findLast(({ fromKilometer }) => fromKilometer <= position) ?? { near: false, pois: [] };
		handle.style.setProperty("--position", share(position));
		handle.dataset.km = `km ${position}`;
		handle.setAttribute("aria-valuenow", position);
		handle.setAttribute("aria-valuetext", `Kilometer ${position}`);
		const ends = [position, ...current.map(({ distanceFromStart }) => distanceFromStart / 1000)];
		range.style.setProperty("--from", share(Math.min(...ends)));
		range.style.setProperty("--to", share(Math.max(...ends)));

		openLabel.textContent = `Um km ${position}`;
		title.textContent = `Übernachtung um km ${position}`;
		count.textContent = current.length;
		const isFar = current.length > 0 && !isNear;
		far.hidden = !isFar;
		far.textContent = `Um km ${position} gibt es nichts. ${current.length > 1 ? "Das sind die nächsten davor und danach." : "Am nächsten ist diese Unterkunft."}`;
		hint.textContent = isFar ? far.textContent : `Verschiebe die Nacht.${reach === null ? "" : ` Jeder Punkt ist eine Unterkunft bis ${formatReach(reach)} neben der Route.`}`;
		sidePanel.setAvailable(current.length > 0);
		// the map and the lists only change if the night has reached other lodgings
		if (current.length !== offered.length || current.some((poi, index) => poi !== offered[index])) {
			offered = current;
			onShow(current);
		}
	}

	function render() {
		renderLine();
		renderNight();
	}

	function setFound(result) {
		const byId = new Map(result.pois.map((poi) => [poi.id, poi]));
		found = result.pois;
		offers = (result.offers ?? []).map((offer) => ({ ...offer, pois: offer.ids.map((id) => byId.get(id)) }));
		reach = result.maxDistanceMeters ?? null;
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
