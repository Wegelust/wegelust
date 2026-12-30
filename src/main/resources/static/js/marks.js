/**
 * Lets the line of the navigation and the mark of a switch move to what has been chosen. The styles place them with
 * anchors, but Safari does not run transitions between anchors.
 */
const TIMING = { duration: 180, easing: "ease-out" };
const SWITCH = ".switch__options";

const movements = new WeakMap();

function move(container, from, to) {
	if (!from || !to || from === to || !from.checkVisibility() || !to.checkVisibility()
		|| matchMedia("(prefers-reduced-motion: reduce)").matches) {
		return;
	}
	const box = container.getBoundingClientRect();
	const inset = (element) => {
		const { left, right } = element.getBoundingClientRect();
		return {
			left: `${left - box.left - container.clientLeft}px`,
			right: `${box.left + container.clientLeft + container.clientWidth - right}px`,
		};
	};
	let start = inset(from);
	const running = movements.get(container);
	if (running?.playState === "running") {
		// where it is right now, it is still on its way
		const { left, right } = getComputedStyle(container, "::before");
		start = { left, right };
		running.cancel();
	}
	movements.set(container, container.animate([start, inset(to)], { ...TIMING, pseudoElement: "::before" }));
}

const chosenIn = (options) => options.querySelector("input:checked + span");

/** What was chosen before the current click or key, null if there is none. */
let before = null;

/** Scripts also change what is chosen, which causes no event. So this compares before the next frame is painted. */
function compareSwitches() {
	if (before) {
		// the click on a label is followed by one on its input
		return;
	}
	before = [...document.querySelectorAll(SWITCH)].map((options) => [options, chosenIn(options)]);
	requestAnimationFrame(() => {
		const compared = before;
		before = null;
		compared.forEach(([options, chosen]) => move(options, chosen, chosenIn(options)));
	});
}

export function moveMarks() {
	if (!CSS.supports("anchor-scope: --chosen")) {
		// every option has its own mark then
		return;
	}
	addEventListener("click", compareSwitches, { capture: true });
	addEventListener("keydown", compareSwitches, { capture: true });

	const navigation = document.querySelector(".site-header__nav");
	new MutationObserver((changes) => {
		const left = changes.find(({ target, oldValue }) => oldValue !== null && !target.hasAttribute("aria-current"));
		move(navigation, left?.target, navigation.querySelector("[aria-current]"));
	}).observe(navigation, { subtree: true, attributeFilter: ["aria-current"], attributeOldValue: true });
}
