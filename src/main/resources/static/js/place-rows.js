import { element } from "./dom.js";
import { REMOVE_ICON } from "./icons.js";

/** Turns the name of a place into a field to search another one, until one is chosen or the field is left. `onClose` is called without a choice. */
export function editName(label, createField, { name, value, role, locate, onChoose, onClose = () => {} }) {
	function back() {
		if (field.isConnected) {
			field.replaceWith(label);
		}
		onClose();
	}
	const field = createField({
		name, value, role, locate, onChoose, onLeave: back,
		onCancel() {
			back();
			label.focus();
		},
	});
	label.replaceWith(field);
	field.focus();
	field.select();
}

/**
 * The row of a start or destination, in a list of stops. A click on its name shows it on the map and allows to search another
 * one, for which `edit` contains what `editName` needs. `onHover` tells whether to emphasize it there.
 */
export function createPlace(symbol, name, { title = name, canRemove = true, createField, edit, onShow, onHover, onRemove }) {
	const item = element("li", "stop");
	const label = element("button", "stop__name", title);
	label.type = "button";
	label.title = title;
	label.addEventListener("click", () => {
		onShow();
		// it stays while something is calculated with it
		if (canRemove) {
			editName(label, createField, { name, value: title, ...edit });
		}
	});
	const remove = element("button", "icon-button");
	remove.innerHTML = REMOVE_ICON;
	remove.type = "button";
	remove.disabled = !canRemove;
	remove.setAttribute("aria-label", `${name} entfernen`);
	remove.addEventListener("click", onRemove);
	for (const event of ["mouseenter", "focusin"]) {
		item.addEventListener(event, () => onHover(true));
	}
	for (const event of ["mouseleave", "focusout"]) {
		item.addEventListener(event, () => onHover(false));
	}
	item.append(element("span", "stop__symbol", symbol), label, remove);
	return item;
}

/** The row of a place that is not set yet, in a list of stops. It contains the field to search it, or only its name without one. */
export function createMissingPlace(symbol, name, field = null) {
	const item = element("li", "stop stop--missing");
	item.append(element("span", "stop__symbol", symbol), field ?? element("span", "stop__name", name));
	return item;
}
