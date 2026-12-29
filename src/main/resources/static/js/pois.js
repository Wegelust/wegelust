import { findPois } from "./api.js";
import { formatKilometers, formatMeters } from "./format.js";
import { ADD_TO_ROUTE_ICON, REMOVE_ICON } from "./icons.js";
import { indexAt, project } from "./line.js";

const TYPES = {
	SUPERMARKET: { label: "Supermarkt", icon: "🛒" },
	CONVENIENCE: { label: "Minimarkt", icon: "🏪" },
	BAKERY: { label: "Bäckerei", icon: "🥐" },
	FUEL: { label: "Tankstelle", icon: "⛽" },
	CEMETERY: { label: "Friedhof", icon: "💧" },
	HUT: { label: "Hütte", icon: "🛖" },
	DRINKING_WATER: { label: "Trinkwasser", icon: "🚰" },
	HOTEL: { label: "Hotel", icon: "🏨" },
	GUEST_HOUSE: { label: "Pension", icon: "🏡" },
	HOSTEL: { label: "Hostel", icon: "🛏️" },
	CAMP_SITE: { label: "Campingplatz", icon: "⛺" },
	HIGHLIGHT: { label: "Highlight", icon: "⭐" },
	OTHER: { label: "Sonstiger POI", icon: "📍" },
};

/** A box with an arrow that leaves it. */
const EXTERNAL_ICON = `<svg viewBox="0 0 20 20" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
	<path d="M8 4H4v12h12v-4M11.5 3H17v5.5M17 3l-8 8"/></svg>`;

const kilometer = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 0 });

function element(name, className, text) {
	const result = document.createElement(name);
	result.className = className;
	if (text !== undefined) {
		result.textContent = text;
	}
	return result;
}

/** If a route leads through an area that has not been imported. */
export const INCOMPLETE_PLACES = "Für einen Teil der Strecke gibt es noch keine Daten. Dort kann es trotzdem Verpflegung geben.";

const LODGINGS = ["HOTEL", "GUEST_HOUSE", "HOSTEL", "CAMP_SITE"];

export const isLodging = ({ type, poiType }) => LODGINGS.includes(poiType ?? type);
/** A highlight can be something else at the same time. */
const labelOf = ({ type, poiType, archived }) =>
	[...[type, poiType].filter(Boolean).map((name) => TYPES[name].label), archived && "gibt es nicht mehr"].filter(Boolean).join(", ");
export const nameOf = (poi) => poi.name ?? labelOf(poi);
export const iconOf = (poi) => TYPES[poi.type].icon;
/** The name together with what it is. */
export const titleOf = (poi) => (poi.name ? `${poi.name} (${labelOf(poi)})` : labelOf(poi));
/** `distance` tells how far away the place is, or how long the detour. */
const detailOf = (poi, distance) => [labelOf(poi), distance, poi.openingHours].filter(Boolean).join(", ");
const formatDistanceToRoute = ({ distanceToRoute, area }) => `${area ? "etwa " : ""}${formatMeters(distanceToRoute)} entfernt`;

function iconButton(icon, title, onClick) {
	const button = element("button", "icon-button");
	button.innerHTML = icon;
	button.type = "button";
	button.title = title;
	button.setAttribute("aria-label", title);
	button.addEventListener("click", onClick);
	return button;
}

/**
 * Search for places along the route, which can be remembered. Found and remembered ones are shown on the map and in the panel.
 * Each group of places, such as supplies or lodgings, has its own search and results.
 * `onAdd` receives a place that should become a waypoint.
 * `onRemember` and `onForget` receive a place, `setRemembered` has to be called afterwards.
 * `onEmphasize` receives the remembered place that is hovered or else selected, or null when there is none any longer.
 * `canPlan` tells whether places can be added to a route now. `actionsFor` returns further buttons for the popup of a place.
 * The elevation profile shows them as well, except those that were only found.
 */
export function createPoiSearch(routeMap, profile, { onAdd, onRemember, onForget, onEmphasize, canPlan, actionsFor }) {
	const groups = [...document.querySelectorAll("[data-pois]")].map((section) => ({
		section,
		name: section.dataset.pois,
		form: section.querySelector(".pois__form"),
		button: section.querySelector(".pois__form [type=submit]"),
		endButton: section.querySelector(".pois__end"),
		status: section.querySelector(".pois__status"),
		list: section.querySelector(".pois__list"),
		gapList: section.querySelector(".pois__gaps"),
		info: section.querySelector(".pois__info"),
		search: null,
		found: [],
		/** The parts of the route without any place. */
		gapLines: [],
	}));
	const rememberedSection = document.querySelector("#remembered");
	const rememberedList = document.querySelector("#remembered-list");

	let route = null;
	let remembered = [];
	/** The places of a saved tour or a file that is previewed. They can only be looked at. */
	let readOnly = [];
	/** Contains the items of the read-only places. */
	let readOnlyList = null;
	/** Whether the read-only places are remembered ones. Undefined if that does not matter. */
	let readOnlyRemembered;
	/** The highlights that are visible, own ones and those of others, with their lists on the page of highlights. */
	let own = [];
	let highlightLists = [];
	/** How much longer and hillier the route would be with a remembered place, or how far away it is, by its id. */
	let detours = new Map();
	/** The markers by the id of their place. A place can be found and remembered, but has only one marker. */
	const markers = new Map();
	/** The only open popup, with the id of its place. */
	let opened = null;
	/** The id of the place below the pointer. */
	let hovered = null;
	/** The remembered place that has been passed to `onEmphasize`. */
	let emphasized = null;

	const isRemembered = ({ id }) => remembered.some((poi) => poi.id === id);

	/** Whether the place is remembered, by the planned route or the saved tour. Undefined if that does not matter. */
	const rememberedState = (poi) => (readOnly.includes(poi) ? readOnlyRemembered : isRemembered(poi));

	function showStatus({ status }, message, isError = false) {
		status.textContent = message;
		status.classList.toggle("message--error", isError);
		status.hidden = !message;
	}

	/** Emphasizes the place with the open popup and, less strongly, the hovered one. On the map and in the lists. */
	function showEmphasis() {
		const isSelected = (id) => id === opened?.id;
		markers.forEach((marker, id) => {
			const { classList } = marker.getElement();
			classList.toggle("marker--highlighted", id === hovered || isSelected(id));
			classList.toggle("marker--selected", isSelected(id));
		});
		profile.highlightPois([hovered, opened?.id].filter(Boolean));
		for (const item of [...groups.flatMap(({ list }) => [...list.children]), ...rememberedList.children,
			...(readOnlyList?.children ?? []), ...highlightLists.flatMap(({ list }) => [...list.children])]) {
			const { id } = item.dataset;
			item.classList.toggle("is-highlighted", id === hovered);
			item.classList.toggle("is-selected", isSelected(id));
		}
		const find = (id) => [...remembered, ...readOnly].find((poi) => poi.id === id);
		const latest = find(hovered) ?? find(opened?.id) ?? null;
		if (latest !== emphasized) {
			emphasized = latest;
			onEmphasize(latest);
		}
	}

	function hover(id) {
		hovered = id;
		showEmphasis();
	}

	function emphasizeOnHover(target, id) {
		for (const event of ["mouseenter", "focusin"]) {
			target.addEventListener(event, () => hover(id));
		}
		for (const event of ["mouseleave", "focusout"]) {
			target.addEventListener(event, () => hover(null));
		}
	}

	function closePopup() {
		opened?.popup.remove();
	}

	function showRememberButton() {
		if (opened?.rememberButton) {
			opened.rememberButton.textContent = isRemembered(opened) ? "Nicht mehr vormerken" : "Vormerken";
		}
	}

	function openPopup(poi, withActions = !readOnly.includes(poi) && canPlan()) {
		closePopup();
		const label = labelOf(poi);
		const content = element("div", "poi-popup");
		content.append(element("strong", "poi-popup__name", nameOf(poi)), element("span", "", label));
		if (poi.openingHours) {
			content.append(element("span", "", poi.openingHours));
		}
		if (poi.website) {
			const link = element("a", "poi-popup__link", poi.website.replace(/^https?:\/\/(www\.)?/i, "").split(/[/?#]/)[0]);
			link.href = poi.website;
			link.target = "_blank";
			link.rel = "noopener noreferrer";
			link.insertAdjacentHTML("beforeend", `\u00a0${EXTERNAL_ICON}`);
			link.append(element("span", "visually-hidden", " (öffnet in neuem Tab)"));
			content.append(link);
		}
		if (poi.fromOthers) {
			content.append(element("p", "poi-popup__details", poi.creator ? `Empfohlen von ${poi.creator}` : "Empfohlen von einem ehemaligen Nutzer"));
		}
		if (poi.description) {
			content.append(element("p", "poi-popup__text", poi.description));
		}
		if (poi.pictures?.length > 0) {
			const pictures = element("div", "poi-popup__pictures");
			pictures.append(...poi.pictures.map((id) => {
				const link = element("a", "");
				link.href = `/bilder/${id}`;
				link.target = "_blank";
				const image = element("img", "");
				image.src = `/bilder/${id}/klein`;
				image.alt = "Bild ansehen (öffnet in neuem Tab)";
				link.append(image);
				return link;
			}));
			content.append(pictures);
		}
		const rememberButton = withActions ? addActions(content, poi) : null;
		if (withActions || own.includes(poi)) {
			content.append(...actionsFor(poi).map((action) => {
				// what it does may change or remove the place
				action.addEventListener("click", closePopup);
				return action;
			}));
		}

		const popup = routeMap.openPopup(content, [poi.lon, poi.lat]);
		opened = { id: poi.id, popup, rememberButton };
		popup.on("close", () => {
			opened = null;
			showEmphasis();
		});
		showRememberButton();
		showEmphasis();
	}

	/** Returns the button to remember the place. */
	function addActions(content, poi) {
		const add = element("button", "button", "Zur Route hinzufügen");
		add.type = "button";
		add.addEventListener("click", () => {
			closePopup();
			onAdd(poi);
		});
		const rememberButton = element("button", "button button--outline");
		rememberButton.type = "button";
		rememberButton.addEventListener("click", () => (isRemembered(poi) ? onForget : onRemember)(poi));
		content.append(add, rememberButton);
		return rememberButton;
	}

	/** Its place is looked up when it is clicked, because that may have been changed. */
	function createMarker(id) {
		const poi = visiblePlaces().get(id);
		const pin = element("div", "marker marker--poi", TYPES[poi.type].icon);
		const marker = routeMap.addMarker(pin, [poi.lon, poi.lat]);
		pin.tabIndex = 0;
		pin.setAttribute("role", "button");
		pin.setAttribute("aria-label", `${labelOf(poi)}: ${nameOf(poi)}`);
		const toggle = () => (opened?.id === id ? closePopup() : openPopup(visiblePlaces().get(id)));
		// the click must not set a waypoint as well
		pin.addEventListener("click", (event) => {
			event.stopPropagation();
			toggle();
		});
		pin.addEventListener("keydown", (event) => {
			if (event.key === "Enter" || event.key === " ") {
				event.preventDefault();
				toggle();
			}
		});
		emphasizeOnHover(pin, poi.id);
		return marker;
	}

	/** Moves the map to the place and opens its popup, or closes that. */
	function select(poi) {
		if (opened?.id === poi.id) {
			closePopup();
			return;
		}
		routeMap.focus([poi.lon, poi.lat], Math.max(routeMap.map.getZoom(), 14));
		openPopup(poi);
	}

	function createItem(poi, distance, distanceFromStart, actions = []) {
		const { icon } = TYPES[poi.type];
		const item = element("li", "pois__item");
		item.dataset.id = poi.id;
		const link = element("button", "pois__name", nameOf(poi));
		link.type = "button";
		link.addEventListener("click", () => select(poi));
		const symbol = element("span", "", icon);
		symbol.setAttribute("aria-hidden", "true");
		item.append(
			symbol,
			link,
			element("span", "pois__km", distanceFromStart === undefined ? "" : formatKilometers(distanceFromStart)),
			element("span", "pois__detail", detailOf(poi, distance)),
		);
		if (actions.length > 0) {
			const group = element("span", "pois__actions");
			group.append(...actions);
			item.append(group);
		}
		emphasizeOnHover(item, poi.id);
		return item;
	}

	function createRememberedItem({ poi, distanceFromStart }) {
		const name = nameOf(poi);
		return createItem(poi, detours.get(poi.id), distanceFromStart, [
			iconButton(ADD_TO_ROUTE_ICON, `${name} zur Route hinzufügen`, () => {
				closePopup();
				onAdd(poi);
			}),
			iconButton(REMOVE_ICON, `${name} nicht mehr vormerken`, () => onForget(poi)),
		]);
	}

	/** All places that are visible, by their id. A remembered one takes the place of the same one that was found. */
	const visiblePlaces = () => {
		// a ride has its own copy of a highlight, usually at the same position
		const others = own.filter(({ lon, lat }) => !readOnly.some((poi) => poi.lon === lon && poi.lat === lat));
		return new Map([...others, ...groups.flatMap(({ found }) => found), ...remembered, ...readOnly].map((poi) => [poi.id, poi]));
	};

	/** Has to be called whenever the found or remembered places change, or the route. */
	function showPlaces() {
		const places = visiblePlaces();
		markers.forEach((marker, id) => {
			const { lng, lat } = marker.getLngLat();
			if (!places.has(id) || places.get(id).lon !== lng || places.get(id).lat !== lat) {
				marker.remove();
				markers.delete(id);
			}
		});
		places.forEach((poi, id) => {
			if (!markers.has(id)) {
				markers.set(id, createMarker(id));
			}
			markers.get(id).getElement().classList.toggle("marker--remembered", rememberedState(poi) === true);
		});
		if (opened && !places.has(opened.id)) {
			closePopup();
		}
		// what has been removed does not tell that the pointer has left it
		hovered = null;

		groups.forEach(({ list, found }) => list.replaceChildren(
			...found.map((poi) => createItem(poi, formatDistanceToRoute(poi), poi.distanceFromStart))));
		const located = remembered.map((poi) =>
			({ poi, distanceFromStart: route ? project([poi.lon, poi.lat], route).distanceFromStart : undefined }));
		if (route) {
			located.sort((a, b) => a.distanceFromStart - b.distanceFromStart);
		}
		const locations = new Map(located.map(({ poi, distanceFromStart }) => [poi.id, distanceFromStart]));
		profile.setPois([...places.values()].filter((poi) => rememberedState(poi) !== false).map((poi) => ({
			id: poi.id,
			icon: iconOf(poi),
			label: titleOf(poi),
			remembered: rememberedState(poi),
			distanceFromStart: locations.has(poi.id) ? locations.get(poi.id) : poi.distanceFromStart,
		})));
		rememberedList.replaceChildren(...located.map(createRememberedItem));
		rememberedSection.hidden = remembered.length === 0;
		if (readOnlyList) {
			readOnlyList.replaceChildren(...readOnly.map((poi) => createItem(poi, detours.get(poi.id), poi.distanceFromStart)));
			readOnlyList.closest(".group").hidden = readOnly.length === 0;
		}
		highlightLists.forEach(({ highlights, list }) => list.replaceChildren(...highlights.map((poi) => createItem(poi))));
		showRememberButton();
		showEmphasis();
	}

	/** The map shows only the gaps of one group, those of two could not be told apart. */
	function showGapsOnMap(latest) {
		const shown = latest.gapLines.length > 0 ? latest : groups.find(({ gapLines }) => gapLines.length > 0);
		routeMap.setGaps(shown?.gapLines ?? []);
	}

	/** Remembered places stay. */
	function clearSearch(group) {
		group.search?.abort();
		group.found = [];
		group.gapLines = [];
		group.endButton.hidden = true;
		showGaps(group, []);
		showGapsOnMap(group);
		showStatus(group, "");
		showPlaces();
	}

	/** Nothing found means something else where there is no data. */
	function resultMessage({ pois, uncovered }, { distances }) {
		const messages = [];
		const missing = uncovered.reduce((sum, { from, to }) => sum + to - from, 0);
		if (missing >= distances.at(-1) - 1 && uncovered.length > 0) {
			return "Für dieses Gebiet gibt es noch keine Daten zu POIs. Der Admin kann die Region ergänzen.";
		}
		if (uncovered.length > 0) {
			const parts = uncovered.map(({ from, to }) => `km ${kilometer.format(from / 1000)} bis ${kilometer.format(to / 1000)}`);
			messages.push(`Keine Daten zu POIs von ${parts.join(", ")}. Dort kann es trotzdem etwas geben.`);
		}
		if (pois.length === 0) {
			messages.unshift("Nichts gefunden. Suche mit größerem Abstand erneut.");
		}
		return messages.join(" ");
	}

	/** In the list, and next to the title, which is visible even if the group is closed. */
	function showGaps({ gapList, info, name }, gaps) {
		const texts = gaps.map(({ from, to }) => `${formatKilometers(to - from)} ohne ${name} ab ${formatKilometers(from)}`);
		gapList.replaceChildren(...texts.map((text) => element("li", "pois__gap", text)));
		info.title = texts.join("\n");
		info.setAttribute("aria-label", info.title);
		info.hidden = texts.length === 0;
	}

	document.addEventListener("keydown", (event) => {
		// the key may also close a dialog or cancel sorting the waypoints
		if (event.key === "Escape" && opened && !event.defaultPrevented && !document.querySelector("dialog[open], .is-sorting")) {
			event.preventDefault();
			closePopup();
		}
	});

	groups.forEach((group) => group.form.addEventListener("submit", async (event) => {
		event.preventDefault();
		const data = new FormData(group.form);
		const types = data.getAll("types");
		clearSearch(group);
		if (types.length === 0) {
			showStatus(group, "Wähle mindestens eine Art aus.", true);
			return;
		}
		const current = new AbortController();
		group.search = current;
		group.button.disabled = true;
		group.endButton.hidden = false;
		showStatus(group, "Suche läuft …");
		try {
			const searched = route;
			const result = await findPois(
				{
					coordinates: searched.coordinates,
					types,
					maxDistanceMeters: Number(data.get("maxDistance")),
					maxGapMeters: Number(data.get("maxGap")) * 1000,
				},
				current.signal,
			);
			showStatus(group, resultMessage(result, searched));
			showGaps(group, result.gaps);
			group.gapLines = result.gaps.map(({ from, to }) =>
				searched.coordinates.slice(indexAt(searched.distances, from), indexAt(searched.distances, to) + 1),
			).filter((line) => line.length > 1);
			showGapsOnMap(group);
			group.found = result.pois;
			showPlaces();
		} catch (error) {
			if (error.name !== "AbortError") {
				showStatus(group, error.message, true);
			}
		} finally {
			if (group.search === current) {
				group.button.disabled = false;
				group.endButton.hidden = group.found.length === 0 && group.gapLines.length === 0;
			}
		}
	}));

	groups.forEach((group) => group.endButton.addEventListener("click", () => {
		clearSearch(group);
		group.button.disabled = false;
		// the pressed button is gone, and the one for searching may be in a closed group
		group.section.querySelector("summary").focus();
	}));

	return {
		/** Results belong to one route and are discarded when it changes. */
		setRoute(newRoute) {
			const unchanged = route && route.coordinates === newRoute?.coordinates;
			route = newRoute;
			if (unchanged) {
				return;
			}
			groups.forEach((group) => {
				clearSearch(group);
				group.button.disabled = false;
				group.section.hidden = !route;
			});
		},
		/** Opens the group with this name and searches its places along the route. Without a longest gap that of the form is used. */
		search(name, { types, maxDistanceMeters, maxGapMeters }) {
			const { section, form } = groups.find((group) => group.name === name);
			form.querySelectorAll("[name=types]").forEach((type) => {
				type.checked = types.includes(type.value);
			});
			form.elements.maxDistance.value = maxDistanceMeters;
			if (maxGapMeters !== null) {
				form.elements.maxGap.value = maxGapMeters / 1000;
			}
			section.open = true;
			form.requestSubmit();
		},
		/** Emphasizes the place with the id, or none if it is null. */
		hover,
		/** Selects the place with the id, or ends that. */
		toggle: (id) => select(visiblePlaces().get(id)),
		/** Tells about a place the route leads to, or stops that. */
		toggleInfo: (poi) => (opened?.id === poi.id ? closePopup() : openPopup(poi, false)),
		/** Returns whether a place was selected. */
		deselect() {
			const selected = opened !== null;
			closePopup();
			return selected;
		},
		/** Receives how much longer and hillier the route would be with each place, or how far away it is, as far as that is known. */
		setDetours(descriptions) {
			detours = descriptions;
			// the items stay, because one of them may be hovered or focused
			for (const item of [...rememberedList.children, ...(readOnlyList?.children ?? [])]) {
				const poi = [...remembered, ...readOnly].find(({ id }) => id === item.dataset.id);
				item.querySelector(".pois__detail").textContent = detailOf(poi, detours.get(poi.id));
			}
		},
		/** Shows the places of a saved tour or a file along its route, with their items in the list. No places remove them. */
		setReadOnly(pois, theirRoute, list, areRemembered) {
			// the ids are only unique within a file
			readOnly = [];
			showPlaces();
			readOnlyList = list;
			readOnlyRemembered = areRemembered;
			readOnly = pois
				.map((poi) => ({ ...poi, distanceFromStart: project([poi.lon, poi.lat], theirRoute).distanceFromStart }))
				.sort((a, b) => a.distanceFromStart - b.distanceFromStart);
			showPlaces();
		},
		/** Shows highlights on the map, and on their page with their items in the lists. */
		setHighlights(lists) {
			highlightLists = lists;
			own = lists.flatMap(({ highlights }) => highlights);
			showPlaces();
		},
		/** Moves the map to the place and opens its popup. */
		show(id) {
			const poi = visiblePlaces().get(id);
			if (poi && opened?.id !== id) {
				select(poi);
			}
		},
		setRemembered(pois) {
			remembered = pois;
			showPlaces();
		},
	};
}
