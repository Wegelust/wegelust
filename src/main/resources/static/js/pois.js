import { findPois } from "./api.js";
import { formatKilometers, formatMeters } from "./format.js";
import { indexAt } from "./line.js";

const TYPES = {
	SUPERMARKET: { label: "Supermarkt", icon: "🛒" },
	BAKERY: { label: "Bäckerei", icon: "🥐" },
	FUEL: { label: "Tankstelle", icon: "⛽" },
	CEMETERY: { label: "Friedhof", icon: "💧" },
};

function element(name, className, text) {
	const result = document.createElement(name);
	result.className = className;
	if (text !== undefined) {
		result.textContent = text;
	}
	return result;
}

/** Search for places along the route. `onAdd` receives a place that should become a waypoint, or is null. */
export function createPoiSearch(routeMap, onAdd) {
	const section = document.querySelector("#pois");
	const form = document.querySelector("#poi-form");
	const button = form.querySelector("button");
	const status = document.querySelector("#poi-status");
	const list = document.querySelector("#poi-list");
	const gapList = document.querySelector("#poi-gaps");

	let route = null;
	let markers = [];
	let search = null;

	function showStatus(message, isError = false) {
		status.textContent = message;
		status.classList.toggle("message--error", isError);
		status.hidden = !message;
	}

	function clear() {
		search?.abort();
		markers.forEach((marker) => marker.remove());
		markers = [];
		list.replaceChildren();
		gapList.replaceChildren();
		routeMap.setGaps([]);
		showStatus("");
	}

	function addPoi(poi) {
		const { label, icon } = TYPES[poi.type];
		const name = poi.name ?? label;

		const popup = element("div", "poi-popup");
		popup.append(element("strong", "poi-popup__name", name), element("span", "", label));
		if (poi.openingHours) {
			popup.append(element("span", "", poi.openingHours));
		}
		if (onAdd) {
			const add = element("button", "button", "Zur Route hinzufügen");
			add.type = "button";
			add.addEventListener("click", () => onAdd({ ...poi, name }));
			popup.append(add);
		}

		const pin = element("div", "marker marker--poi", icon);
		const marker = routeMap.addMarker(pin, [poi.lon, poi.lat]).setPopup(routeMap.createPopup(popup));
		pin.setAttribute("aria-label", `${label}: ${name}`);
		// the click must not set a waypoint as well
		pin.addEventListener("click", (event) => {
			event.stopPropagation();
			marker.togglePopup();
		});
		markers.push(marker);

		const item = element("li", "pois__item");
		const link = element("button", "pois__name", name);
		link.type = "button";
		link.addEventListener("click", () => {
			routeMap.map.easeTo({ center: [poi.lon, poi.lat], zoom: Math.max(routeMap.map.getZoom(), 14) });
			if (!marker.getPopup().isOpen()) {
				marker.togglePopup();
			}
		});
		const symbol = element("span", "", icon);
		symbol.setAttribute("aria-hidden", "true");
		const distance = `${poi.area ? "etwa " : ""}${formatMeters(poi.distanceToRoute)} entfernt`;
		item.append(
			symbol,
			link,
			element("span", "pois__km", formatKilometers(poi.distanceFromStart)),
			element("span", "pois__detail", [label, distance, poi.openingHours].filter(Boolean).join(", ")),
		);
		list.append(item);
	}

	function addGap({ from, to }) {
		gapList.append(
			element("li", "pois__gap", `${formatKilometers(to - from)} ohne Verpflegung ab ${formatKilometers(from)}`),
		);
	}

	form.addEventListener("submit", async (event) => {
		event.preventDefault();
		const data = new FormData(form);
		const types = data.getAll("types");
		clear();
		if (types.length === 0) {
			showStatus("Wähle mindestens eine Art aus.", true);
			return;
		}
		const current = new AbortController();
		search = current;
		button.disabled = true;
		showStatus("Suche läuft …");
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
			if (result.tooShort) {
				showStatus("Die Route ist zu kurz für eine Suche. Anfang und Ende werden zum Schutz deiner Adresse ausgelassen.");
				return;
			}
			showStatus(result.pois.length === 0 ? "Nichts gefunden. Suche mit größerem Abstand erneut." : `${result.pois.length} gefunden`);
			result.gaps.forEach(addGap);
			routeMap.setGaps(
				result.gaps.map(({ from, to }) =>
					searched.coordinates.slice(indexAt(searched.distances, from), indexAt(searched.distances, to) + 1),
				).filter((line) => line.length > 1),
			);
			result.pois.forEach(addPoi);
		} catch (error) {
			if (error.name !== "AbortError") {
				showStatus(error.message, true);
			}
		} finally {
			if (search === current) {
				button.disabled = false;
			}
		}
	});

	return {
		/** Results belong to one route and are discarded when it changes. */
		setRoute(newRoute) {
			route = newRoute;
			clear();
			button.disabled = false;
			section.hidden = !route;
		},
	};
}
