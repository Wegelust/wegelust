/** Long enough to not flicker when the pointer only passes by. */
const DELAY_MS = 400;
/** Long enough to cross the space between two elements without the tooltip disappearing. */
const LEAVE_DELAY_MS = 80;
const MOVE_MS = 160;
/** Distance to the element and to the edge of the window. */
const GAP = 6;

const tooltip = document.createElement("div");
tooltip.className = "tooltip";
// it is above everything else, including dialogs
tooltip.popover = "manual";
// screen readers get the text from the element itself
tooltip.setAttribute("aria-hidden", "true");

/** The element whose tooltip is shown or was dismissed while the pointer is still on it. */
let target = null;
let timer = null;
let movement = null;

const isOpen = () => tooltip.matches(":popover-open");

/** Takes the text away from the browser, which would show its own tooltip. Also works for the buttons of MapLibre. */
function adoptTitle(element) {
	const text = element.title;
	if (!text) {
		return;
	}
	element.dataset.tooltip = text;
	element.removeAttribute("title");
	if (element.getAttribute("aria-label") !== text && element.textContent.trim() !== text) {
		element.setAttribute("aria-description", text);
	}
}

/** The tooltip would only repeat what can already be read. */
function isRedundant(element) {
	return element.textContent.trim() === element.dataset.tooltip && element.scrollWidth <= element.clientWidth;
}

function place() {
	const anchor = target.getBoundingClientRect();
	const { width, height } = tooltip.getBoundingClientRect();
	let left = anchor.left + (anchor.width - width) / 2;
	let top = anchor.top - height - GAP;
	if (target.closest(".maplibregl-ctrl")) {
		// the buttons are on top of each other, the tooltip must not cover the next one
		left = anchor.left - width - GAP;
		top = anchor.top + (anchor.height - height) / 2;
	} else if (top < GAP) {
		top = anchor.bottom + GAP;
	}
	tooltip.style.left = `${Math.max(GAP, Math.min(left, document.documentElement.clientWidth - width - GAP))}px`;
	tooltip.style.top = `${top}px`;
}

function show() {
	if (!target.isConnected || isRedundant(target)) {
		return;
	}
	tooltip.textContent = target.dataset.tooltip;
	tooltip.showPopover();
	place();
}

/** Lets the visible tooltip glide to the current target. */
function move() {
	// where it is right now, it can still be on its way
	const from = tooltip.getBoundingClientRect();
	movement?.cancel();
	tooltip.textContent = target.dataset.tooltip;
	place();
	if (matchMedia("(prefers-reduced-motion: reduce)").matches) {
		return;
	}
	const to = tooltip.getBoundingClientRect();
	// from center to center, because the widths differ
	const x = from.left + from.width / 2 - to.left - to.width / 2;
	const y = from.top + from.height / 2 - to.top - to.height / 2;
	movement = tooltip.animate([{ translate: `${x}px ${y}px` }, { translate: "0 0" }], { duration: MOVE_MS, easing: "ease-out" });
}

function hide() {
	clearTimeout(timer);
	tooltip.hidePopover();
}

function enter(element) {
	const next = element?.closest?.("[title], [data-tooltip]") ?? null;
	if (next) {
		adoptTitle(next);
	}
	if (next === target) {
		return;
	}
	clearTimeout(timer);
	target = next;
	if (!isOpen()) {
		if (target) {
			timer = setTimeout(show, DELAY_MS);
		}
	} else if (!target) {
		timer = setTimeout(hide, LEAVE_DELAY_MS);
	} else if (isRedundant(target)) {
		hide();
	} else {
		move();
	}
}

/** Replaces the tooltips of the browser, which take long to appear, for everything with a `title`. */
export function setupTooltips() {
	document.body.append(tooltip);

	document.addEventListener("pointerover", (event) => {
		// nothing is explained while something is dragged, and a finger would cover it
		if (event.pointerType !== "touch" && event.buttons === 0) {
			enter(event.target);
		}
	}, true);
	document.addEventListener("pointermove", () => {
		if (!isOpen() || !target) {
			return;
		}
		// markers can move with the pointer or be removed below it
		if (target.isConnected) {
			place();
		} else {
			target = null;
			hide();
		}
	});
	document.documentElement.addEventListener("pointerleave", () => enter(null));

	document.addEventListener("focusin", (event) => {
		if (event.target.matches(":focus-visible")) {
			enter(event.target);
		}
	});
	document.addEventListener("focusout", () => enter(null));

	for (const event of ["pointerdown", "keydown", "wheel", "scroll"]) {
		document.addEventListener(event, hide, { capture: true, passive: true });
	}
}
