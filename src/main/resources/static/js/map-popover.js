/** For the choices below the box for the map. When one opens, the keyboard can be used at once. */
export function setupMapPopover(popover) {
	popover.addEventListener("toggle", ({ newState }) => {
		if (newState === "open") {
			(popover.querySelector("input:checked") ?? popover.querySelector("input"))?.focus();
		}
	});
	// closes only the popover, not the tour or place behind it as well
	document.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && popover.matches(":popover-open")) {
			event.preventDefault();
			popover.hidePopover();
		}
	}, true);
	// a click on the map that closes the popover does nothing else, such as adding a waypoint
	let closing = false;
	document.addEventListener("pointerdown", ({ target }) => {
		closing = popover.matches(":popover-open") && Boolean(target.closest("#map"));
	}, true);
	document.addEventListener("click", (event) => {
		if (closing && event.target.closest("#map")) {
			event.stopPropagation();
		}
		closing = false;
	}, true);
}
