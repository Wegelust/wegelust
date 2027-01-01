/** A field that is still being revealed cannot have the focus. */
function reportWhenVisible(field) {
	if (field.checkVisibility({ contentVisibilityAuto: true })) {
		field.reportValidity();
	} else if (field.closest("details").open) {
		requestAnimationFrame(() => reportWhenVisible(field));
	}
}

/**
 * The options at the top of the planner, which open below their name. A mistake in a field that is not visible would prevent
 * its form from being submitted without telling why, so its option is opened.
 */
export function setupOptions() {
	document.querySelectorAll(".option").forEach((option) => option.addEventListener("invalid", ({ target }) => {
		if (!option.open) {
			option.open = true;
			reportWhenVisible(target);
		}
	}, { capture: true }));
}
