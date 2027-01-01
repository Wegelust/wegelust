/**
 * A panel next to the one of the planner, for what has been found. The button there opens and closes it. Without anything to
 * show both are hidden, but whether the panel is open is kept for the next time. Something else may open it instead of the
 * button, then `opener` returns that.
 */
export function createSidePanel(panel, openButton, opener = () => openButton) {
	let available = false;
	let open = false;

	function update() {
		// the focus would be lost
		const focused = panel.contains(document.activeElement);
		openButton.hidden = !available || opener() !== openButton;
		openButton.setAttribute("aria-expanded", available && open);
		panel.hidden = !(available && open);
		if (focused && panel.hidden) {
			opener().focus();
		}
	}

	function setOpen(newOpen) {
		open = newOpen;
		update();
	}

	openButton.addEventListener("click", () => {
		setOpen(panel.hidden);
		if (!panel.hidden) {
			panel.focus();
		}
	});
	panel.querySelector(".side-panel__close").addEventListener("click", () => setOpen(false));
	document.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && !panel.hidden && !event.defaultPrevented && !document.querySelector("dialog[open], :popover-open, .is-sorting")) {
			event.preventDefault();
			setOpen(false);
		}
	});

	return {
		/** Whether there is something to show. */
		setAvailable(newAvailable) {
			available = newAvailable;
			update();
		},
		/** Does not move the focus, because the user may be doing something else. */
		open: () => setOpen(true),
		close: () => setOpen(false),
	};
}
