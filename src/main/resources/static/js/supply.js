import { iconOf, labelOf } from "./pois.js";
import { remember, remembered } from "./remembered.js";

/** What a stop leads to if any place is fine, but the user has not chosen any along the route. */
const USUAL_TYPES = ["SUPERMARKET", "BAKERY", "DRINKING_WATER"];
const ANY_ICON = "🍴";
const MAX_STOPS = 6;

const list = new Intl.ListFormat("de-DE", { type: "disjunction" });

/**
 * The supplies while planning. A switch shows those along the route. Without a route it leads the suggested round trips to stops,
 * each has a position and a kind of place. The settings of both are in a panel next to the one of the planner.
 * `onChange` receives the types that should be visible along the route, or null if they are switched off.
 */
export function createSupply(onChange) {
	const section = document.querySelector("#supply");
	const enabled = document.querySelector("#supply-switch");
	const openButton = document.querySelector("#supply-open");
	const panel = document.querySelector("#supply-panel");
	const routePart = document.querySelector("#supply-route");
	const typeInputs = [...routePart.querySelectorAll("[name=types]")];
	const stopPart = document.querySelector("#supply-stops");
	const line = document.querySelector("#stop-line");
	const lineEnd = document.querySelector("#stop-line-end");
	const addButton = document.querySelector("#stop-line-add");
	const lineHint = document.querySelector("#stop-line-hint");
	const editor = document.querySelector("#stop-editor");
	const editorTitle = document.querySelector("#stop-editor-title");
	const anyHint = document.querySelector("#stop-any");

	/** Length of the round trip in kilometers. */
	let distance = 60;
	/** `type` is null if any place is fine. Those that have not been `moved` are spread evenly. */
	let stops = remembered.supply.stops.map((stop) => ({ ...stop }));
	let selected = null;

	const chosenTypes = () => typeInputs.filter(({ checked }) => checked).map(({ value }) => value);
	const anyTypes = () => (chosenTypes().length > 0 ? chosenTypes() : USUAL_TYPES);
	const describe = (stop) => `${stop.type ? labelOf(stop.type) : "Beliebige Verpflegung"} bei Kilometer ${kmOf(stop)}`;
	const within = (km) => Math.min(Math.max(Math.round(km), 1), Math.max(1, distance - 1));

	/** A shorter round trip does not change the stop, because it may become longer again. */
	const kmOf = ({ km }) => within(km);

	function changed() {
		remember("supply", { visible: enabled.checked, types: chosenTypes(), stops });
		onChange(enabled.checked ? chosenTypes() : null);
	}

	/** Whoever changes the settings wants them to apply. */
	function apply() {
		enabled.checked = true;
		changed();
	}

	function spread() {
		if (!stops.some(({ moved }) => moved)) {
			stops.forEach((stop, index) => {
				stop.km = within((distance * (index + 1)) / (stops.length + 1));
			});
		}
	}

	function place(handle, stop) {
		handle.style.setProperty("--position", `${(100 * kmOf(stop)) / distance}%`);
		handle.dataset.km = `km ${kmOf(stop)}`;
		handle.setAttribute("aria-valuenow", kmOf(stop));
		handle.setAttribute("aria-valuetext", describe(stop));
	}

	function move(handle, stop, km) {
		stop.km = within(km);
		stop.moved = true;
		place(handle, stop);
		showEditor();
	}

	function createHandle(stop) {
		const handle = document.createElement("button");
		handle.type = "button";
		handle.className = "stop-line__stop";
		handle.textContent = stop.type ? iconOf(stop) : ANY_ICON;
		handle.setAttribute("role", "slider");
		handle.setAttribute("aria-label", "Stopp");
		handle.setAttribute("aria-valuemin", 1);
		handle.setAttribute("aria-valuemax", distance - 1);
		handle.classList.toggle("is-selected", stop === selected);
		place(handle, stop);
		handle.addEventListener("pointerdown", (event) => {
			if (event.button !== 0) {
				return;
			}
			const startX = event.clientX;
			const startKm = kmOf(stop);
			const { width } = line.getBoundingClientRect();
			let dragged = false;
			handle.setPointerCapture(event.pointerId);
			const listeners = new AbortController();
			const { signal } = listeners;
			handle.addEventListener("pointermove", (moved) => {
				// a click may move the pointer a little
				dragged ||= Math.abs(moved.clientX - startX) > 3;
				if (dragged) {
					move(handle, stop, startKm + ((moved.clientX - startX) / width) * distance);
				}
			}, { signal });
			for (const end of ["pointerup", "pointercancel"]) {
				handle.addEventListener(end, () => {
					listeners.abort();
					if (dragged) {
						apply();
						render(stop);
					}
				}, { signal });
			}
			// otherwise the click after dragging would select the stop or end that
			handle.addEventListener("click", (click) => {
				if (dragged) {
					click.stopImmediatePropagation();
				}
			}, { once: true, capture: true });
		});
		handle.addEventListener("click", () => {
			selected = stop === selected ? null : stop;
			render(stop);
		});
		handle.addEventListener("keydown", (event) => {
			const steps = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1, PageDown: -5, PageUp: 5 };
			if (event.key in steps) {
				event.preventDefault();
				move(handle, stop, kmOf(stop) + steps[event.key]);
				apply();
			} else if (event.key === "Delete" || event.key === "Backspace") {
				event.preventDefault();
				remove(stop);
			}
		});
		return handle;
	}

	function showEditor() {
		editor.hidden = !selected;
		if (selected) {
			editorTitle.textContent = `Stopp bei km ${kmOf(selected)}`;
			editor.querySelector(`[value="${selected.type ?? ""}"]`).checked = true;
			anyHint.hidden = selected.type !== null;
			anyHint.textContent = `Egal heißt ${list.format(anyTypes().map(labelOf))}.`;
		}
	}

	/** The handle of the `focused` stop is a new one and gets the focus. */
	function render(focused = null) {
		stops.sort((a, b) => a.km - b.km);
		const handles = stops.map(createHandle);
		line.replaceChildren(...handles);
		lineEnd.textContent = `${distance} km`;
		addButton.disabled = stops.length >= MAX_STOPS;
		lineHint.textContent = stops.length === 0 ? "Ohne Stopp achtet die Suche nicht auf Verpflegung."
			: "Verschiebe einen Stopp oder klicke ihn an, um die Art zu ändern.";
		lineHint.hidden = selected !== null;
		showEditor();
		if (focused) {
			handles[stops.indexOf(focused)]?.focus();
		}
	}

	function add() {
		const type = stops.at(-1)?.type ?? null;
		if (stops.some(({ moved }) => moved)) {
			// in the middle of the longest part without one
			const limits = [0, ...stops.map(kmOf), distance];
			const gaps = limits.slice(1).map((to, index) => ({ from: limits[index], length: to - limits[index] }));
			const { from, length } = gaps.reduce((longest, gap) => (gap.length > longest.length ? gap : longest));
			stops.push({ km: within(from + length / 2), type, moved: true });
		} else {
			stops.push({ km: distance, type, moved: false });
			spread();
		}
		apply();
		render();
	}

	function remove(stop) {
		stops = stops.filter((other) => other !== stop);
		selected = null;
		spread();
		apply();
		render();
		addButton.focus();
	}

	function setOpen(open) {
		panel.hidden = !open;
		openButton.setAttribute("aria-expanded", open);
	}

	function close() {
		// the focus would be lost
		const focused = panel.contains(document.activeElement);
		setOpen(false);
		if (focused) {
			openButton.focus();
		}
	}

	openButton.addEventListener("click", () => {
		if (panel.hidden) {
			setOpen(true);
			panel.focus();
		} else {
			close();
		}
	});
	panel.querySelector("#supply-close").addEventListener("click", close);
	document.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && !panel.hidden && !event.defaultPrevented && !document.querySelector("dialog[open], :popover-open, .is-sorting")) {
			event.preventDefault();
			close();
		}
	});
	enabled.addEventListener("change", changed);
	routePart.addEventListener("change", apply);
	routePart.addEventListener("submit", (event) => event.preventDefault());
	addButton.addEventListener("click", add);
	document.querySelector("#stop-remove").addEventListener("click", () => remove(selected));
	editor.addEventListener("change", (event) => {
		selected.type = event.target.value || null;
		apply();
		render();
	});

	enabled.checked = remembered.supply.visible;
	typeInputs.forEach((input) => {
		input.checked = remembered.supply.types.includes(input.value);
	});
	render();
	onChange(enabled.checked ? chosenTypes() : null);

	return {
		/** Whether the supplies belong to a "route" or to "suggestions". Null hides them. */
		setMode(mode) {
			section.hidden = mode === null;
			if (mode === null) {
				close();
			}
			routePart.hidden = mode !== "route";
			stopPart.hidden = mode !== "suggestions";
			// the types may have changed
			showEditor();
		},
		/** The length of the round trips in kilometers. */
		setDistance(kilometers) {
			if (kilometers >= 5 && kilometers !== distance) {
				distance = kilometers;
				spread();
				render();
			}
		},
		/** Where the suggested round trips should lead to. Empty if supplies do not matter. */
		stops: () => (enabled.checked ? stops.map((stop) => ({ types: stop.type ? [stop.type] : anyTypes(), meters: kmOf(stop) * 1000 })) : []),
		close,
	};
}
