import { remember, remembered } from "./remembered.js";

/** From known to new ways, in the order of the slider. */
const WAYS = ["KNOWN", "SOME_NEW", "MANY_NEW", "NEW"];
/** Only its ends are labeled, screen readers tell all of them. */
const WAYS_NAMES = ["Bekannt", "Etwas neu", "Viel neu", "Möglichst neu"];

/** A slider for how much should be new. All of them have the same value, which is remembered. */
export function createNovelty(slider) {
	const showName = () => slider.setAttribute("aria-valuetext", WAYS_NAMES[slider.value]);

	function update() {
		slider.value = WAYS.indexOf(remembered.loop.ways);
		showName();
	}

	slider.addEventListener("input", showName);
	slider.addEventListener("change", () => remember("loop", { ways: WAYS[slider.value] }));
	update();

	return {
		ways: () => WAYS[slider.value],
		/** Another slider may have been moved. */
		update,
	};
}
