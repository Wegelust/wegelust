import { enterHome, forgetHome, loadHome, rejectHome } from "./api.js";
import { element } from "./dom.js";
import { HOME_ICON } from "./icons.js";
import { panelMessage, watchReachability } from "./reachability.js";

const SOURCES = { RECOGNIZED: "Aus deinen Fahrten erkannt", ENTERED: "Von dir eingetragen" };

/** The town is only needed where there is more space. Coordinates stay complete. */
const shortAddress = (address) => address.replace(/^(.*\p{L}.*), [^,]*$/u, "$1");

function createButton(style, text, onClick) {
	const button = element("button", `button ${style}`.trim(), text);
	button.type = "button";
	button.addEventListener("click", onClick);
	return button;
}

function createActions(...buttons) {
	const actions = element("div", "dialog__actions");
	actions.append(...buttons);
	return actions;
}

/**
 * Where the user lives, in the settings. What is chosen there is stored immediately. `createField` makes the field to search
 * the address, `onChange` is called after each change. Null in the demo account, where everybody would see it.
 */
export function setupHome(createField, onChange) {
	const content = document.querySelector("#home-content");
	const errorMessage = document.querySelector("#home-error");
	const value = document.querySelector("#home-value");
	if (!content) {
		return null;
	}

	function showError(message) {
		errorMessage.textContent = message;
		errorMessage.hidden = !message;
	}

	async function change(action) {
		showError("");
		content.inert = true;
		try {
			show(await action());
			onChange();
		} catch (error) {
			showError(panelMessage(error));
		} finally {
			content.inert = false;
		}
	}

	/** `onLeave` returns to what was there before. */
	const createSearch = (onLeave) => createField({
		name: "Adresse", onMap: false, onChoose: ({ lon, lat, label }) => change(() => enterHome({ lon, lat, address: label })),
		onCancel: onLeave, onLeave,
	});

	function createPlace(name, details) {
		const place = element("div", "home");
		place.innerHTML = HOME_ICON;
		place.append(element("span", "", name), element("span", "hint", details));
		return place;
	}

	function createQuestion(moved) {
		const question = element("div", "home__question");
		question.append(element("strong", "", "Bist du umgezogen?"), element("p", "hint", `Du startest jetzt meist hier: ${moved.details}`),
			createActions(
				createButton("", "Ja, übernehmen", () => change(() => enterHome({ ...moved, address: moved.details }))),
				createButton("button--quiet", "Nein", () => change(() => rejectHome(moved)))));
		return question;
	}

	function show(home) {
		const { source, place, moved, recognized } = home;
		// while the group is closed
		value.textContent = moved ? "Umgezogen?" : place ? shortAddress(place.details) : "Noch nicht bekannt";
		value.classList.toggle("disclosure__value--question", Boolean(moved));
		if (source === "UNKNOWN") {
			content.replaceChildren(createSearch(() => {}));
			return;
		}
		const row = createPlace(place.details || "Adresse gerade nicht bekannt", SOURCES[source]);
		const edit = createButton("button--outline", "Ändern", () => {
			const field = createSearch(() => show(home));
			content.replaceChildren(row, field);
			field.focus();
		});
		const actions = createActions(edit);
		if (source === "ENTERED") {
			actions.append(createButton("button--quiet", recognized ? "Wieder automatisch erkennen" : "Entfernen", () => change(forgetHome)));
		}
		content.replaceChildren(row, actions, ...(moved ? [createQuestion(moved)] : []));
	}

	let isMissing = false;

	/** The rides may have changed since the last time. */
	async function open() {
		showError("");
		isMissing = false;
		try {
			show(await loadHome());
		} catch (error) {
			isMissing = true;
			showError(panelMessage(error));
		}
	}

	watchReachability((problem) => {
		if (!problem && isMissing) {
			open();
		}
	});

	return { open };
}
