/** Name and bike of a tour can be changed where they are shown. Only then it can also be deleted, so that it does not happen by accident. */
export function setupTourEdit(panel) {
	const form = () => panel.querySelector("#tour-edit");
	const button = () => panel.querySelector("[data-tour-edit]");

	function edit(editing) {
		form().reset();
		form().hidden = !editing;
		panel.querySelectorAll("[data-tour-read]").forEach((element) => {
			element.hidden = editing;
		});
		if (editing) {
			form().elements.name.select();
		} else {
			button().focus();
		}
	}

	panel.addEventListener("click", ({ target }) => {
		if (target.closest("[data-tour-edit]")) {
			edit(true);
		} else if (target.closest("[data-tour-edit-cancel]")) {
			edit(false);
		}
	});
	// before the tour itself is left
	panel.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && !event.defaultPrevented && event.target.closest("#tour-edit")) {
			event.preventDefault();
			edit(false);
		}
	});
}
