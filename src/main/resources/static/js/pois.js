import { findLodgings, findPoisInArea, findSupplies } from "./api.js";
import { element } from "./dom.js";
import { formatKilometers, formatMeters } from "./format.js";
import { ADD_TO_ROUTE_ICON, REMOVE_ICON } from "./icons.js";
import { project } from "./line.js";
import { clusterPlaces, clusterZoom, SEPARATE_ZOOM } from "./place-clusters.js";
import { animateDetails } from "./popup-details.js";
import { panelMessage } from "./reachability.js";

const TYPES = {
	SUPERMARKET: { label: "Supermarkt", icon: "🛒" },
	CONVENIENCE: { label: "Minimarkt", icon: "🏪" },
	BAKERY: { label: "Bäckerei", icon: "🥐" },
	CAFE: { label: "Café", icon: "☕" },
	ICE_CREAM: { label: "Eisdiele", icon: "🍦" },
	FUEL: { label: "Tankstelle", icon: "⛽" },
	CEMETERY: { label: "Friedhof", icon: "💧" },
	HUT: { label: "Hütte", icon: "🛖" },
	DRINKING_WATER: { label: "Trinkwasser", icon: "🚰" },
	HOTEL: { label: "Hotel", icon: "🏨" },
	GUEST_HOUSE: { label: "Pension", icon: "🏡" },
	HOSTEL: { label: "Hostel", icon: "🛏️" },
	CAMP_SITE: { label: "Campingplatz", icon: "⛺" },
	OTHER: { label: "Sonstiger POI", icon: "📍" },
};

/** A box with an arrow that leaves it. */
const EXTERNAL_ICON = `<svg viewBox="0 0 20 20" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
	<path d="M8 4H4v12h12v-4M11.5 3H17v5.5M17 3l-8 8"/></svg>`;

const wholeNumber = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 0 });

/** If a route leads through an area that has not been imported. */
export const INCOMPLETE_PLACES = "Für einen Teil der Strecke gibt es noch keine Daten. Dort kann es trotzdem Verpflegung geben.";

const NO_PLACES = "Für dieses Gebiet gibt es noch keine Daten zu POIs. Der Admin kann die Region ergänzen.";

/** What is searched along the route, by the name of its group: how it is called, and what finds it. */
const ALONG_ROUTE = {
	supply: { title: "Verpflegung", find: findSupplies },
	lodging: { title: "Übernachtung", find: findLodgings },
};
/** While the route is changed several times in a row only the last one matters. */
const SEARCH_DELAY_MILLIS = 300;

/** For places of several kinds. */
export const ANY_SUPPLY_ICON = "🍴";
const ANY_LODGING_ICON = "🛏️";

const LODGINGS = ["HOTEL", "GUEST_HOUSE", "HOSTEL", "CAMP_SITE"];

/** The supplies that can be looked for in an area, in the order of the settings. */
const AREA_SUPPLIES = ["SUPERMARKET", "BAKERY", "CAFE", "ICE_CREAM", "DRINKING_WATER", "FUEL", "CONVENIENCE", "CEMETERY", "HUT"];

export const isLodging = ({ type }) => LODGINGS.includes(type);
export const nameOf = (poi) => poi.name ?? TYPES[poi.type].label;
export const labelOf = (type) => TYPES[type].label;
export const iconOf = (poi) => TYPES[poi.type].icon;
/** How far away from the route was searched. */
export const formatReach = (meters) => (meters < 1000 ? `${meters} m` : `${(meters / 1000).toLocaleString("de-DE")} km`);
/** The name together with what it is. */
export const titleOf = (poi) => (poi.name ? `${poi.name} (${TYPES[poi.type].label})` : TYPES[poi.type].label);
/** `distance` tells how far away the place is, or how long the detour. */
const detailOf = (poi, distance) => [TYPES[poi.type].label, poi.bikeFriendly && "fahrradfreundlich", poi.tents && "Zelte möglich", distance, poi.openingHours]
	.filter(Boolean).join(", ");
/** For supplies along the route. The icon tells what they are, except for cemeteries: a drop could be any water. */
const supplyDetailOf = (poi) => [poi.type === "CEMETERY" && poi.name && !/friedhof/i.test(poi.name) && TYPES[poi.type].label, poi.bikeFriendly && "fahrradfreundlich", poi.hours]
	.filter(Boolean).join(", ");
/** Rounded, because the map shows where it is. */
const formatDetour = ({ atRoute, area, distanceToRoute }) =>
	(atRoute ? "am Weg" : `${area ? "etwa " : ""}${formatMeters(Math.round(distanceToRoute / 10) * 10)}`);
export const formatDistanceToRoute = ({ distanceToRoute, area }) => `${area ? "etwa " : ""}${formatMeters(distanceToRoute)} entfernt`;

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
 * Each group of places, such as supplies or lodgings, has its own search and results. They are searched again whenever the route
 * changes. One kind of supplies, or lodgings, can also be searched in the visible part of the map, with or without a route. Found places that
 * are too close to each other share a marker.
 * `onAdd` receives a place that should become a waypoint.
 * `onRemember` and `onForget` receive a place, `setRemembered` has to be called afterwards.
 * `onEmphasize` receives the remembered place that is hovered or else selected, or null when there is none any longer.
 * The elevation profile shows them as well, except those that were only found.
 */
export function createPoiSearch(routeMap, profile, { onAdd, onRemember, onForget, onEmphasize, arrivalAt = () => null }) {
	const groups = [...document.querySelectorAll("[data-pois]")].map((section) => ({
		section,
		name: section.dataset.pois,
		status: section.querySelector(".pois__status") ?? document.querySelector(`#${section.dataset.pois}-status`),
		// what is along the route has its list in a panel of its own
		list: section.querySelector(".pois__list") ?? document.querySelector(`#${section.dataset.pois}-list`),
		search: null,
		/** What is searched along the route, or null if nothing should be. */
		types: null,
		timer: null,
		found: [],
		/** How many of them are in the list, if the others are only on the map. */
		listed: Infinity,
		/** Receives what was found instead of showing all of it. */
		onResult: null,
	}));
	const inArea = groups.find(({ name }) => name === "area");
	const alongRoute = groups.filter((group) => group !== inArea);
	const groupOf = (name) => groups.find((group) => group.name === name);
	// a shared tour has no planner
	const rememberedSection = document.querySelector("#remembered") ?? element("section", "");
	const rememberedList = document.querySelector("#remembered-list") ?? element("ul", "");

	let route = null;
	let remembered = [];
	/** The places of a saved tour or a file that is previewed. They can only be looked at. */
	let readOnly = [];
	/** Contains the items of the read-only places. */
	let readOnlyList = null;
	/** Whether the read-only places are remembered ones. Undefined if that does not matter. */
	let readOnlyRemembered;
	/** How much longer and hillier the route would be with a remembered place, or how far away it is, by its id. */
	let detours = new Map();
	/** All places on the map, by their id. A place can be found and remembered, but is there only once. */
	let places = new Map();
	/** The markers by the id of the place they are at, each with its `cluster`. It may stand for other places as well. */
	const markers = new Map();
	/** What the places have been combined for. */
	let shownZoom = null;
	/** The only open popup, with the id of its place. That of a waypoint has the waypoint, and an id only if that is a place. */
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
		markers.forEach(({ marker, cluster }, id) => {
			const { classList } = marker.getElement();
			classList.toggle("marker--highlighted", isSelected(id) || cluster.members.some((member) => member.id === hovered));
			classList.toggle("marker--selected", isSelected(id));
		});
		profile.highlightPois([hovered, opened?.id].filter(Boolean));
		for (const item of [...groups.flatMap(({ list }) => [...list.children]), ...rememberedList.children,
			...(readOnlyList?.children ?? [])]) {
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

	/** What is known about the place. */
	function describe(poi) {
		const content = element("div", "poi-popup");
		content.append(element("strong", "poi-popup__name", nameOf(poi)), element("span", "", TYPES[poi.type].label));
		if (poi.bikeFriendly) {
			content.append(element("span", "", "🚲 Als fahrradfreundlich ausgezeichnet"));
		}
		if (poi.tents) {
			content.append(element("span", "", "Zelte möglich"));
		}
		// a remembered place does not have it itself
		const times = poi.times ?? groupOf("supply")?.found.find(({ id }) => id === poi.id)?.times;
		if (times) {
			const list = element("dl", "opening-times");
			times.periods.forEach(({ title, lines }) => {
				if (title) {
					list.append(element("dt", "opening-times__period", title));
				}
				lines.forEach((line) => list.append(element("dt", "", line.days), element("dd", "", line.times)));
			});
			content.append(list);
		}
		if (poi.openingHours && !times?.complete) {
			content.append(element("span", "poi-popup__source", `Angabe in OpenStreetMap: ${poi.openingHours}`));
		}
		const arrival = arrivalAt(poi.id);
		if (arrival) {
			content.append(element("span", "", arrival));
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
		return content;
	}

	function showPopup(content, lngLat, state) {
		const popup = routeMap.openPopup(content, lngLat);
		opened = { ...state, popup };
		popup.on("close", () => {
			opened = null;
			showMarkers();
		});
		showRememberButton();
		showMarkers();
	}

	function openPopup(poi, withActions = !readOnly.includes(poi), details = []) {
		closePopup();
		const content = describe(poi);
		content.append(...details.map((detail) => element("span", "", detail)));
		const rememberButton = withActions ? addActions(content, poi) : null;
		showPopup(content, [poi.lon, poi.lat], { id: poi.id, rememberButton });
	}

	function openWaypoint(waypoint, { poi, name, details, onRemove }) {
		closePopup();
		const content = poi ? describe(poi) : element("div", "poi-popup");
		if (!poi) {
			content.append(element("strong", "poi-popup__name", name));
		}
		content.append(...details.map((detail) => element("span", "", detail)));
		if (onRemove) {
			const remove = element("button", "button button--outline button--danger", "Entfernen");
			remove.type = "button";
			remove.addEventListener("click", () => {
				closePopup();
				onRemove();
			});
			content.append(remove);
		}
		showPopup(content, [waypoint.lon, waypoint.lat], { id: poi?.id, waypoint });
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

	/** Whether the marker stands for several places of which none is more important. */
	const isBundle = ({ members, fixed }) => members.length > 1 && !fixed;

	/** Of one kind or several. */
	function bundleIcon([first, ...others]) {
		if (others.every(({ type }) => type === first.type)) {
			return iconOf(first);
		}
		return isLodging(first) ? ANY_LODGING_ICON : ANY_SUPPLY_ICON;
	}

	function createMarker({ place: { id, lon, lat } }) {
		const pin = element("div", "marker marker--poi");
		const marker = routeMap.addMarker(pin, [lon, lat]);
		pin.tabIndex = 0;
		pin.setAttribute("role", "button");
		const toggle = () => {
			const { cluster } = markers.get(id);
			if (isBundle(cluster)) {
				closePopup();
				routeMap.fit(cluster.members.map((member) => [member.lon, member.lat]), { animate: true, maxZoom: SEPARATE_ZOOM });
			} else if (opened?.id === id) {
				closePopup();
			} else {
				openPopup(cluster.place);
			}
		};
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
		emphasizeOnHover(pin, id);
		return marker;
	}

	function updateMarker({ marker, cluster }) {
		const { place, members } = cluster;
		const pin = marker.getElement();
		const bundle = isBundle(cluster);
		pin.textContent = bundle ? bundleIcon(members) : iconOf(place);
		pin.classList.toggle("marker--remembered", rememberedState(place) === true);
		pin.classList.toggle("marker--bundle", members.length > 1);
		pin.classList.toggle("marker--bike-friendly", members.some(({ bikeFriendly }) => bikeFriendly));
		if (members.length > 1) {
			pin.dataset.count = wholeNumber.format(members.length);
		} else {
			delete pin.dataset.count;
		}
		const kinds = [...new Set(members.map(({ type }) => labelOf(type)))].join(", ");
		const others = members.length > 1 ? `, hier sind ${members.length} Orte` : "";
		pin.setAttribute("aria-label", bundle ? `${members.length} Orte, heranzoomen: ${kinds}` : `${labelOf(place.type)}: ${nameOf(place)}${place.bikeFriendly ? ", fahrradfreundlich" : ""}${others}`);
	}

	/** Combines places that are too close to each other at this zoom. Only what is on the map or next to it gets a marker. */
	function showMarkers() {
		shownZoom = clusterZoom(routeMap.map.getZoom());
		const bounds = routeMap.map.getBounds();
		const [width, height] = [bounds.getEast() - bounds.getWest(), bounds.getNorth() - bounds.getSouth()];
		const isNear = ({ lon, lat }) => lon > bounds.getWest() - width / 2 && lon < bounds.getEast() + width / 2
			&& lat > bounds.getSouth() - height / 2 && lat < bounds.getNorth() + height / 2;
		const clusters = new Map(clusterPlaces([...places.values()], shownZoom, {
			// a selected place stays visible, no matter how far one zooms out
			isFixed: (poi) => poi.id === opened?.id || rememberedState(poi) !== false,
			kindOf: isLodging,
		}).filter(({ place }) => isNear(place)).map((cluster) => [cluster.place.id, cluster]));
		markers.forEach(({ marker }, id) => {
			if (!clusters.has(id)) {
				// it does not tell any longer when the pointer leaves it
				if (id === hovered && marker.getElement().matches(":hover, :focus")) {
					hovered = null;
				}
				marker.remove();
				markers.delete(id);
			}
		});
		clusters.forEach((cluster, id) => {
			const shown = { marker: markers.get(id)?.marker ?? createMarker(cluster), cluster };
			markers.set(id, shown);
			updateMarker(shown);
		});
		showEmphasis();
	}

	routeMap.map.on("zoom", () => {
		if (places.size > 0 && clusterZoom(routeMap.map.getZoom()) !== shownZoom) {
			showMarkers();
		}
	});
	routeMap.map.on("moveend", () => places.size > 0 && showMarkers());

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

	/** When it is open is below the name, where it is on the right. */
	function createSupplyItem(poi) {
		const item = createItem(poi, null, poi.distanceFromStart);
		if (poi.name) {
			item.querySelector(".pois__name").append(element("span", "visually-hidden", ` (${labelOf(poi.type)})`));
		}
		item.querySelector(".pois__detail").textContent = supplyDetailOf(poi);
		const detour = element("span", "pois__detour", formatDetour(poi));
		if (!poi.atRoute) {
			detour.append(element("span", "visually-hidden", " neben der Route"));
		}
		item.append(detour);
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
	const visiblePlaces = () =>
		new Map([...groups.flatMap(({ found }) => found), ...remembered, ...readOnly].map((poi) => [poi.id, poi]));

	/** Places in an area do not belong to a route, but while there is one it matters how far away they are. */
	function locate(poi) {
		if (!route) {
			return poi;
		}
		const { distance, distanceFromStart } = project([poi.lon, poi.lat], route);
		return { ...poi, distanceToRoute: distance, distanceFromStart };
	}

	/** Has to be called whenever the found or remembered places change, or the route. */
	function showPlaces() {
		places = visiblePlaces();
		if (opened && !opened.waypoint && !places.has(opened.id)) {
			closePopup();
		}
		// what has been removed does not tell that the pointer has left it
		hovered = null;

		groups.forEach((group) => {
			const { list, found, onFound } = group;
			const listed = group === inArea ? found.slice(0, group.listed).map(locate) : found;
			list.replaceChildren(...listed.map((poi) => group.name === "supply" ? createSupplyItem(poi)
				: createItem(poi, poi.distanceToRoute === undefined ? null : formatDistanceToRoute(poi), poi.distanceFromStart)));
			onFound?.(found.length);
		});
		const located = remembered.map((poi) =>
			({ poi, distanceFromStart: route ? project([poi.lon, poi.lat], route).distanceFromStart : undefined }));
		if (route) {
			located.sort((a, b) => a.distanceFromStart - b.distanceFromStart);
		}
		const locations = new Map(located.map(({ poi, distanceFromStart }) => [poi.id, distanceFromStart]));
		// those in an area have nothing to do with the route, and a night has its own line
		const supplies = new Set(groupOf("supply")?.found);
		profile.setPois([...places.values()].filter((poi) => rememberedState(poi) !== false || supplies.has(poi)).map((poi) => ({
			id: poi.id,
			icon: iconOf(poi),
			label: titleOf(poi),
			remembered: rememberedState(poi),
			optional: rememberedState(poi) === false,
			distanceFromStart: locations.has(poi.id) ? locations.get(poi.id) : poi.distanceFromStart,
		})));
		rememberedList.replaceChildren(...located.map(createRememberedItem));
		rememberedSection.hidden = remembered.length === 0;
		if (readOnlyList) {
			readOnlyList.replaceChildren(...readOnly.map((poi) => createItem(poi, detours.get(poi.id), poi.distanceFromStart)));
			readOnlyList.closest(".group").hidden = readOnly.length === 0;
		}
		showRememberButton();
		showMarkers();
	}

	function showFound(group, result) {
		if (group.onResult) {
			group.onResult(result);
		} else {
			group.found = result.pois;
			showPlaces();
		}
	}

	/** Remembered places stay. */
	function clearSearch(group) {
		clearTimeout(group.timer);
		group.search?.abort();
		showStatus(group, "");
		showFound(group, { pois: [] });
	}

	/** What is visible stays until the new places are found, unless there is no route any longer. */
	function searchAlong(group) {
		const { title, find } = ALONG_ROUTE[group.name];
		clearTimeout(group.timer);
		group.search?.abort();
		if (!route || !group.types) {
			clearSearch(group);
			return;
		}
		if (group.types.length === 0) {
			clearSearch(group);
			showStatus(group, `Wähle bei „${title}“ mindestens eine Art aus.`);
			return;
		}
		group.timer = setTimeout(async () => {
			const current = new AbortController();
			group.search = current;
			const searched = route;
			try {
				const result = await find({ coordinates: searched.coordinates, types: group.types }, current.signal);
				showStatus(group, resultMessage(result, searched, `Bis ${formatReach(result.maxDistanceMeters)} neben der Route gibt es nichts davon.`));
				showFound(group, result);
			} catch (error) {
				if (error.name !== "AbortError") {
					clearSearch(group);
					showStatus(group, panelMessage(error), true);
				}
			}
		}, SEARCH_DELAY_MILLIS);
	}

	function endAreaSearch() {
		if (inArea && !inArea.section.hidden) {
			clearSearch(inArea);
			inArea.section.hidden = true;
		}
	}

	/**
	 * The places of these types on the visible part of the map, called `name`. The best ones close to the clicked place are in the
	 * list.
	 */
	async function searchArea(types, name, { lng, lat }) {
		clearSearch(inArea);
		const current = new AbortController();
		inArea.search = current;
		inArea.section.querySelector("h2").textContent = `${name} im Kartenausschnitt`;
		inArea.section.hidden = false;
		showStatus(inArea, "Suche läuft …");
		inArea.section.scrollIntoView({ block: "nearest" });
		try {
			const result = await findPoisInArea({ ...routeMap.visibleArea(), center: [lng, lat], types }, current.signal);
			showStatus(inArea, areaMessage(result));
			inArea.found = result.pois;
			inArea.listed = result.listed;
			showPlaces();
		} catch (error) {
			if (error.name !== "AbortError") {
				showStatus(inArea, panelMessage(error), true);
			}
		}
	}

	function areaMessage({ pois, listed: count, more, coverage }) {
		if (coverage === "NONE" && pois.length === 0) {
			return NO_PLACES;
		}
		const messages = [];
		const listed = pois.some(({ bikeFriendly }) => bikeFriendly)
			? `Hier stehen ${count}, fahrradfreundliche zuerst, dann die nächsten zu deinem Klick.` : null;
		if (pois.length === 0) {
			messages.push("In diesem Ausschnitt gibt es nichts davon.");
		} else if (more) {
			messages.push(`Es gibt zu viele, die Karte zeigt nur ${listed ? wholeNumber.format(pois.length) : `die ${wholeNumber.format(pois.length)} nächsten zu deinem Klick`}. ${listed ?? `Die ersten ${count} stehen hier.`}`);
		} else if (pois.length > count) {
			messages.push(`${wholeNumber.format(pois.length)} auf der Karte. ${listed ?? `Die ${count} nächsten zu deinem Klick stehen hier.`}`);
		}
		if (coverage !== "ALL") {
			messages.push("Für einen Teil des Ausschnitts gibt es noch keine Daten. Dort kann es trotzdem etwas geben.");
		}
		return messages.join(" ");
	}

	inArea?.section.querySelector(".pois__close").addEventListener("click", endAreaSearch);

	/** Lets the user choose what to look for on the visible part of the map. */
	function openAreaMenu(lngLat) {
		closePopup();
		const content = element("div", "poi-popup");
		const createChoice = (types, symbol, label, name = label) => {
			const choice = element("button", "area-menu__choice");
			choice.type = "button";
			const icon = element("span", "", symbol);
			icon.setAttribute("aria-hidden", "true");
			choice.append(icon, label);
			choice.addEventListener("click", () => {
				closePopup();
				searchArea(types, name, lngLat);
			});
			return choice;
		};
		const createChoices = (...choices) => {
			const box = element("div", "area-menu");
			box.append(...choices);
			return box;
		};
		const ofType = (type) => createChoice([type], TYPES[type].icon, labelOf(type));
		// looked for less often than supplies
		const lodgings = element("details", "area-menu__more");
		lodgings.append(element("summary", "area-menu__title", ALONG_ROUTE.lodging.title),
			// where to sleep often matters more than what kind of place it is
			createChoices(createChoice(LODGINGS, ANY_LODGING_ICON, "Alle Arten", "Unterkünfte"), ...LODGINGS.map(ofType)));
		content.append(element("strong", "poi-popup__name", "Im Kartenausschnitt suchen"),
			createChoices(...AREA_SUPPLIES.map(ofType)), lodgings);
		// like that of a waypoint it closes when the route changes
		showPopup(content, lngLat, { waypoint: {} });
		animateDetails(lodgings, opened.popup, lngLat);
	}

	/** Nothing found means something else where there is no data. */
	function resultMessage({ pois, uncovered }, { distances }, nothing) {
		const messages = [];
		const missing = uncovered.reduce((sum, { from, to }) => sum + to - from, 0);
		if (missing >= distances.at(-1) - 1 && uncovered.length > 0) {
			return NO_PLACES;
		}
		if (uncovered.length > 0) {
			const parts = uncovered.map(({ from, to }) => `km ${wholeNumber.format(from / 1000)} bis ${wholeNumber.format(to / 1000)}`);
			messages.push(`Keine Daten zu POIs von ${parts.join(", ")}. Dort kann es trotzdem etwas geben.`);
		}
		if (pois.length === 0) {
			messages.unshift(nothing);
		}
		return messages.join(" ");
	}

	document.addEventListener("keydown", (event) => {
		// the key may also close a dialog or cancel sorting the waypoints
		if (event.key === "Escape" && opened && !event.defaultPrevented && !document.querySelector("dialog[open], .is-sorting")) {
			event.preventDefault();
			closePopup();
		}
	});

	return {
		/** What is searched along the route is searched again when it changes. */
		setRoute(newRoute) {
			const unchanged = route && route.coordinates === newRoute?.coordinates;
			route = newRoute;
			if (unchanged) {
				return;
			}
			alongRoute.forEach(searchAlong);
			// what was found in an area stays, but is somewhere else along the route
			if (inArea?.found.length > 0) {
				showPlaces();
			}
		},
		/**
		 * Shows supplies of these types along each route from now on, or none with null. `onFound` receives how many there are
		 * whenever they are shown.
		 */
		setSupplies(types, onFound) {
			Object.assign(groupOf("supply"), { types, onFound });
			searchAlong(groupOf("supply"));
		},
		/** The same for lodgings, but only those of `showLodgings` are visible. `onResult` receives the `pois` that are found, by their distance, and
		 * the `offers` for a night. */
		setLodgings(types, onResult) {
			Object.assign(groupOf("lodging"), { types, onResult });
			searchAlong(groupOf("lodging"));
		},
		showLodgings(pois) {
			groupOf("lodging").found = pois;
			showPlaces();
		},
		openAreaMenu,
		endAreaSearch,
		/** Emphasizes the place with the id, or none if it is null. */
		hover,
		/** Selects the place with the id, or ends that. */
		toggle: (id) => select(visiblePlaces().get(id)),
		/** Tells about a place that cannot be changed, or stops that. `details` are further lines. */
		toggleInfo: (poi, details = []) => (opened?.id === poi.id ? closePopup() : openPopup(poi, false, details)),
		/**
		 * Tells about a waypoint of the planned route, or stops that. `poi` is the place it leads to, if there is one, and
		 * `details` are further lines. Without `onRemove` it has to stay. The popup must be closed when the waypoints change.
		 */
		toggleWaypoint: (waypoint, options) => (opened?.waypoint === waypoint ? closePopup() : openWaypoint(waypoint, options)),
		closeWaypoint() {
			if (opened?.waypoint) {
				closePopup();
			}
		},
		/** Whether the popover of the place with this id is open. */
		isOpen: (id) => opened?.id === id,
		/** Whether the popover of a place or waypoint is open. */
		hasSelection: () => opened !== null,
		/** Returns whether a place or waypoint was selected. */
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
		setRemembered(pois) {
			remembered = pois;
			showPlaces();
		},
	};
}
