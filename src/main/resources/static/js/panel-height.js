/** From this share of the available height on a panel takes all of it, which is the golden section. */
const FILL_FROM = 0.618;
/** Below this share it is only as high as its content again. That is less, so that it does not alternate between both. */
const FILL_UNTIL = 0.5;

/**
 * Lets a panel take the whole height as soon as its content needs a good part of it, as a small gap below it would look
 * accidental. Less content keeps a small box, so that more of the map is visible.
 */
export function setupPanelHeight(panel) {
	let visible = false;

	// not the height of the panel, which is the result of this
	const contentHeight = () => [...panel.children]
		.filter((child) => getComputedStyle(child).position !== "absolute")
		.reduce((sum, child) => sum + child.offsetHeight, 0);

	function update() {
		const wasVisible = visible;
		visible = panel.checkVisibility();
		if (!visible) {
			return;
		}
		// not a number on small screens, where the height is fixed
		const available = parseFloat(getComputedStyle(panel).maxHeight);
		const filled = wasVisible && panel.classList.contains("is-filled");
		const fill = contentHeight() >= available * (filled ? FILL_UNTIL : FILL_FROM);
		if (fill === panel.classList.contains("is-filled")) {
			return;
		}
		if (wasVisible) {
			panel.classList.toggle("is-filled", fill);
			return;
		}
		// a panel that has just been opened has its height at once
		panel.style.transition = "none";
		panel.classList.toggle("is-filled", fill);
		panel.getBoundingClientRect();
		panel.style.transition = "";
	}

	const sizes = new ResizeObserver(update);
	const observeContent = () => [...panel.children].forEach((child) => sizes.observe(child));
	sizes.observe(panel);
	observeContent();
	// a list or tour that is loaded replaces the previous one
	new MutationObserver(observeContent).observe(panel, { childList: true });
	window.addEventListener("resize", update);
}
