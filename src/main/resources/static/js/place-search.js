import { enterHome, loadFrequentPlaces, rejectHome, searchPlaces } from "./api.js";
import { element } from "./dom.js";
import { HOME_ICON, LOCATION_ICON, REMOVE_ICON } from "./icons.js";
import { panelMessage } from "./reachability.js";

/** While somebody is typing there is no request for each letter. */
const TYPING_MILLIS = 120;
const MIN_LENGTH = 2;
/** The map only moves to a place where the pointer or the choice stays for a moment. */
const PREVIEW_MILLIS = 250;
/** Close enough to recognize where a place is that is far away, and from where on that is not possible any longer. */
const PLACE_ZOOM = 13;
const MIN_ZOOM = 9;

/** Which places can be found at all. Those elsewhere often have the name of something here, so the hits alone do not tell that. */
const AREA = JSON.parse(document.body.dataset.searchArea || "[]");
/** Countries have a sign that everybody knows from cars. */
const SIGNS = { Deutschland: "D", Österreich: "A", Schweiz: "CH" };
/** There is only one line for them. */
const MAX_SIGNS = 5;

function createNote(...content) {
	const note = element("li", "place-list__message");
	note.setAttribute("role", "option");
	note.setAttribute("aria-disabled", "true");
	note.append(...content);
	return note;
}

/** Below the hits, short because it is always there. Null if it is not known. */
function createArea() {
	if (AREA.length === 0) {
		return null;
	}
	const createSign = (text, title) => {
		const sign = element("abbr", "place-list__country", text);
		sign.title = title;
		return sign;
	};
	// the short signs first, they say the most
	const names = [...AREA.filter((name) => SIGNS[name]), ...AREA.filter((name) => !SIGNS[name])];
	const others = names.slice(names.length > MAX_SIGNS ? MAX_SIGNS - 1 : MAX_SIGNS);
	const area = createNote("Sucht in", ...names.slice(0, names.length - others.length).map((name) => createSign(SIGNS[name] ?? name, name)),
		...(others.length > 0 ? [createSign(`+${others.length}`, others.join(", "))] : []));
	area.classList.add("place-list__area");
	area.setAttribute("aria-label", `Sucht in ${AREA.join(", ")}`);
	return area;
}

const createNothingFound = (onMap) => createNote(element("strong", "", "Nichts gefunden."),
	AREA.length > 0 ? ` Die Suche kennt nur: ${AREA.join(", ")}.` : "", onMap ? " Für andere Orte klicke auf die Karte." : "");

const isRecognizable = (routeMap, position) => routeMap.isVisible(position) && routeMap.map.getZoom() >= MIN_ZOOM;

/** Moves the map to the places of a route after one of them was chosen, unless all of them can already be seen well. */
export function showPlaces(routeMap, places) {
	const positions = places.map(({ lon, lat }) => [lon, lat]);
	if (positions.every((position) => isRecognizable(routeMap, position))) {
		return;
	}
	if (positions.length === 1) {
		routeMap.visit(positions[0], { zoom: PLACE_ZOOM, minZoom: MIN_ZOOM });
	} else {
		routeMap.fit(positions, { animate: true });
	}
}

/**
 * Fields to search places by their name. The hits are in a list below the field, the chosen one of them is shown on the map.
 * Only one field is used at a time, so all of them share the list. `reload` has to be called when the frequent places have changed.
 */
export function createPlaceSearch(routeMap) {
	const list = element("ul", "place-list");
	list.id = "place-list";
	list.popover = "manual";
	list.setAttribute("role", "listbox");
	list.setAttribute("aria-label", "Treffer");
	document.body.append(list);
	// the field keeps the focus while the list is used
	list.addEventListener("mousedown", (event) => event.preventDefault());
	const pin = element("div", "marker marker--preview");
	let marker = null;
	let previewTimer = 0;
	/** Where the map was before it has moved to a hit. */
	let view = null;
	/** Null until they are loaded. Without them everything else still works. */
	let frequent = null;
	let loaded;
	function reload() {
		loaded = loadFrequentPlaces().catch(() => frequent ?? { home: null, moved: null, starts: [], destinations: [] }).then((places) => {
			frequent = places;
		});
		return loaded;
	}
	reload();

	function hidePreview() {
		clearTimeout(previewTimer);
		marker?.remove();
		marker = null;
	}

	/** Moves the map only if somebody looks through the hits, not with each letter. */
	function preview(place, move) {
		hidePreview();
		if (!place || place.lon === undefined) {
			return;
		}
		const position = [place.lon, place.lat];
		marker = routeMap.addMarker(pin, position);
		if (move) {
			previewTimer = setTimeout(() => {
				const { map } = routeMap;
				// it may still be on the way to another hit
				if (map.isMoving() || !isRecognizable(routeMap, position)) {
					view ??= { center: map.getCenter(), zoom: map.getZoom() };
					routeMap.visit(position, { zoom: PLACE_ZOOM, minZoom: MIN_ZOOM });
				}
			}, PREVIEW_MILLIS);
		}
	}

	function returnToView() {
		if (view) {
			routeMap.returnTo(view);
		}
		view = null;
	}

	/**
	 * `name` tells what the field is for. As `role` "start" or "destination" it suggests the home of the user and other places
	 * where their rides often start or end, before anything is typed. With `locate` the location of the user can be chosen as well. `onChoose` receives a
	 * place with `lon`, `lat` and `label`, which is null for that location. `onCancel` is called after Escape, `onLeave` when
	 * the field has lost the focus without a choice. `onMap` tells whether a click on the map chooses a place as well.
	 */
	function createField({ name, value = "", role = null, locate = null, onMap = true, onChoose, onCancel = () => {}, onLeave = () => {} }) {
		const input = element("input", "field__input stop__search");
		input.type = "text";
		input.value = value;
		input.placeholder = `${name} suchen`;
		input.maxLength = 200;
		input.autocomplete = "off";
		input.spellcheck = false;
		input.dataset.noDrag = "";
		for (const [key, text] of Object.entries({
			role: "combobox", "aria-label": `${name} suchen`, "aria-autocomplete": "list", "aria-expanded": "false", "aria-controls": list.id,
		})) {
			input.setAttribute(key, text);
		}

		let options = [];
		let active = -1;
		let timer = 0;
		let request = null;
		/** The text the options belong to. */
		let found = null;
		/** Whether Enter was faster than the search. */
		let takeFirst = false;
		let done = false;

		const isOpen = () => input.getAttribute("aria-expanded") === "true";

		function stopSearch() {
			clearTimeout(timer);
			request?.abort();
			request = null;
		}

		function close() {
			hidePreview();
			if (isOpen()) {
				input.setAttribute("aria-expanded", "false");
				input.removeAttribute("aria-activedescendant");
				list.hidePopover();
				list.replaceChildren();
			}
			options = [];
			active = -1;
		}

		function activate(index, move) {
			active = index;
			[...list.children].forEach((item, i) => item.setAttribute("aria-selected", i === index));
			if (options[index]) {
				input.setAttribute("aria-activedescendant", `place-${index}`);
				list.children[index].scrollIntoView({ block: "nearest" });
			} else {
				input.removeAttribute("aria-activedescendant");
			}
			preview(options[index], move);
		}

		/** With `onReject` it is a question, which can also be answered with no. */
		function createOption({ name: title, details, kind, icon, onReject }, index) {
			const item = element("li", "place-list__item");
			item.id = `place-${index}`;
			item.setAttribute("role", "option");
			const text = element("span", "place-list__name", title);
			if (icon) {
				item.classList.add("place-list__item--icon");
				text.insertAdjacentHTML("afterbegin", icon);
			}
			item.append(text);
			const more = [kind, details].filter(Boolean).join(" · ");
			if (more) {
				item.append(element("span", "place-list__details", more));
			}
			if (onReject) {
				item.classList.add("place-list__item--question");
				const reject = element("button", "icon-button");
				reject.type = "button";
				reject.tabIndex = -1;
				reject.innerHTML = REMOVE_ICON;
				reject.title = "Nein, nicht mehr fragen";
				reject.setAttribute("aria-label", reject.title);
				reject.addEventListener("click", (event) => {
					event.stopPropagation();
					answer(onReject);
				});
				item.append(reject);
			}
			item.addEventListener("pointermove", () => index !== active && activate(index, true));
			item.addEventListener("click", () => choose(options[index]));
			return item;
		}

		/** The note is below the options, or there without any. */
		function show(newOptions, note = null) {
			close();
			options = newOptions;
			if (options.length === 0 && !note) {
				return;
			}
			list.replaceChildren(...options.map(createOption), ...(note ? [note] : []));
			document.querySelector(".stop__search--open")?.classList.remove("stop__search--open");
			input.classList.add("stop__search--open");
			input.setAttribute("aria-expanded", "true");
			list.showPopover();
			activate(options.length > 0 ? 0 : -1, false);
		}

		function showProblem(error) {
			const message = panelMessage(error);
			show([], message ? createNote(message) : null);
		}

		/** The field stays open, as this is not about the place that is searched. */
		async function answer(action) {
			try {
				await action();
				await reload();
				if (document.activeElement === input && !input.value.trim()) {
					show(ownPlaces());
				}
			} catch (error) {
				showProblem(error);
			}
		}

		async function choose(option) {
			if (option.onConfirm) {
				answer(option.onConfirm);
				return;
			}
			stopSearch();
			done = true;
			close();
			view = null;
			if (option.locate) {
				input.disabled = true;
				const position = await locate();
				input.disabled = false;
				done = false;
				if (position) {
					onChoose({ lon: position.lng, lat: position.lat, label: null });
				} else {
					onCancel();
				}
				return;
			}
			onChoose({ lon: option.lon, lat: option.lat, label: option.label ?? null });
		}

		const home = () => (role && frequent?.home ? [{ ...frequent.home, icon: HOME_ICON }] : []);
		const ownPlaces = () => [
			...home(),
			...({ start: frequent?.starts, destination: frequent?.destinations }[role] ?? []),
			...(locate ? [{ name: "Mein Standort", icon: LOCATION_ICON, locate: true }] : []),
			...(role && frequent?.moved ? [moved(frequent.moved)] : []),
		];
		const moved = (place) => ({
			name: `${place.name} ist mein neues Zuhause`, icon: HOME_ICON, lon: place.lon, lat: place.lat,
			onConfirm: () => enterHome({ ...place, address: place.details }), onReject: () => rejectHome(place),
		});
		/** Somebody may also type it. */
		const homeNamed = (text) => home().filter(() => "zuhause".startsWith(text.toLowerCase().replaceAll(" ", "")));

		async function search() {
			const text = input.value.trim();
			stopSearch();
			if (text.length < MIN_LENGTH) {
				found = text;
				show(text ? [] : ownPlaces());
				if (!text && !frequent) {
					await loaded;
					if (document.activeElement === input && !input.value.trim() && !done) {
						show(ownPlaces());
					}
				}
				return;
			}
			const current = new AbortController();
			request = current;
			const center = view?.center ?? routeMap.map.getCenter();
			const { lng: lon, lat } = center.wrap();
			try {
				const places = [...homeNamed(text),
					...await searchPlaces({ text, lon, lat, zoom: view?.zoom ?? routeMap.map.getZoom() }, current.signal)];
				if (current.signal.aborted) {
					return;
				}
				found = text;
				// coordinates are valid everywhere
				show(places, places.length === 0 ? createNothingFound(onMap) : places[0].kind === "Koordinaten" ? null : createArea());
				if (takeFirst && places.length > 0) {
					choose(places[0]);
				}
			} catch (error) {
				if (error.name !== "AbortError" && !current.signal.aborted) {
					found = null;
					showProblem(error);
				}
			}
			takeFirst = false;
			if (request === current) {
				request = null;
			}
		}

		function cancel() {
			done = true;
			stopSearch();
			close();
			returnToView();
			input.value = value;
			found = null;
			onCancel(input);
			done = false;
		}

		input.addEventListener("input", () => {
			takeFirst = false;
			stopSearch();
			timer = setTimeout(search, input.value.trim().length < MIN_LENGTH ? 0 : TYPING_MILLIS);
		});
		input.addEventListener("focus", () => {
			done = false;
			// a name that is already there only is a start for another one
			if (!value || input.value !== value) {
				search();
			}
		});
		input.addEventListener("blur", () => {
			stopSearch();
			close();
			view = null;
			if (!done && input.isConnected) {
				onLeave(input);
			}
		});
		input.addEventListener("keydown", (event) => {
			const step = { ArrowDown: 1, ArrowUp: -1 }[event.key];
			if (event.isComposing) {
				return;
			}
			if (step) {
				event.preventDefault();
				if (options.length > 0) {
					activate((active + step + options.length) % options.length, true);
				} else {
					search();
				}
			} else if (event.key === "Enter") {
				event.preventDefault();
				// still held since it has opened the field
				if (event.repeat) {
					return;
				}
				const text = input.value.trim();
				if (options[active] && (options[active].locate || found === text)) {
					choose(options[active]);
				} else if (value && text === value.trim()) {
					// the name that was already there, nobody has searched it
					cancel();
				} else if (text.length >= MIN_LENGTH && found !== text) {
					takeFirst = true;
					if (!request) {
						search();
					}
				}
			} else if (event.key === "Escape") {
				// nothing else reacts to it, such as the tour or place behind the panel
				event.preventDefault();
				event.stopPropagation();
				cancel();
			}
		});
		return input;
	}

	return {
		createField, reload,
		/** The home of the user as a place, or null if it is not known. */
		async home() {
			await loaded;
			return frequent?.home ?? null;
		},
	};
}
