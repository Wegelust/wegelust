import { LOCATION_ICON, REMOVE_ICON } from "./icons.js";

function element(name, className, text = "") {
	const result = document.createElement(name);
	result.className = className;
	result.textContent = text;
	return result;
}

/** The row of a start or destination, in a list of stops. A click on its name shows it on the map. `onHover` tells whether to emphasize it there. */
export function createPlace(symbol, name, { title = name, canRemove = true, onShow, onHover, onRemove }) {
	const item = element("li", "stop");
	const label = element("button", "stop__name", title);
	label.type = "button";
	label.title = "Auf der Karte zeigen";
	label.addEventListener("click", onShow);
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

/**
 * The row of a start or destination that is not set yet, in a list of stops. With `locate` it has a button to use the
 * location of the user, `onLocated` receives it unless there was a problem.
 */
export function createMissingPlace(symbol, name, { locate = null, onLocated } = {}) {
	const item = element("li", "stop stop--missing");
	item.append(element("span", "stop__symbol", symbol), element("span", "stop__name", name));
	if (locate) {
		const button = element("button", "button button--quiet stop__locate");
		button.type = "button";
		button.innerHTML = LOCATION_ICON;
		button.append("Mein Standort");
		button.addEventListener("click", async () => {
			button.disabled = true;
			const position = await locate();
			button.disabled = false;
			if (position) {
				onLocated(position);
			}
		});
		item.append(button);
	}
	return item;
}
