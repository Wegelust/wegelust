import { LOCATION_ICON } from "./icons.js";
import { setupMapPopover } from "./map-popover.js";

/** Close enough to recognize the surroundings. */
const LOCATION_ZOOM = 14;
/** Pixels between the location and the edge of the circle, if the location is not known exactly. */
const MAX_RADIUS = 200;
/** A location this old is still good enough, asking again takes a few seconds. */
const MAX_AGE = 60_000;
const TIMEOUT = 15_000;
/** In meters. Without GPS the browser may only know the town, that is no place to start from. */
const MAX_START_ACCURACY = 1000;
/** The meaning of `code` in the error of the browser. */
const PERMISSION_DENIED = 1;

const PROBLEMS = {
	blocked: ["Standort ist im Browser gesperrt", "Wegelust darf nicht erneut fragen. Du kannst ihn im Browser wieder erlauben."],
	declined: ["Standort ist nicht freigegeben", "Erlaube ihn, wenn der Browser fragt. Fragt er nicht, lade die Seite neu."],
	system: ["Kein Zugriff auf den Standort", "Wegelust darf ihn nutzen, aber der Browser bekommt ihn nicht. Prüfe die Ortungsdienste in den Einstellungen deines Computers."],
	inexact: ["Standort ist zu ungenau", "Der Browser kennt nur die Gegend. Klicke auf die Karte, um den Startpunkt zu setzen."],
	unknown: ["Standort nicht gefunden", "Versuche es gleich noch einmal. Die Ortungsdienste deines Computers müssen eingeschaltet sein."],
};

/** Browsers keep the choice of the user in different places. Those based on Chrome also call themselves Chrome and Safari. */
function browserName() {
	const { userAgent } = navigator;
	if (/Edg|OPR/.test(userAgent)) {
		return "other";
	}
	return ["Firefox", "Chrome", "Safari"].find((name) => userAgent.includes(`${name}/`))?.toLowerCase() ?? "other";
}

/** What the user has chosen, "prompt", "granted" or "denied". Null if the browser does not tell. */
async function queryPermission() {
	try {
		return await navigator.permissions.query({ name: "geolocation" });
	} catch {
		return null;
	}
}

/**
 * The button that moves the map to the location of the user, and the part of the settings that shows whether the browser
 * allows that. Only the browser can change it once it is blocked. The location is only sent to the server as the start of
 * a route or search.
 */
export function setupLocation(routeMap) {
	const { map } = routeMap;
	const section = document.querySelector("#location-settings");
	const listState = document.querySelector("#location-state");
	const mapState = document.querySelector("#map-settings-state");
	const popover = document.querySelector("#location-problem");
	const allowButton = document.querySelector("#location-allow");
	const { button, setVisible } = routeMap.addButton("Zu meinem Ort", LOCATION_ICON, () => locate());
	const buttons = [button, allowButton];
	button.classList.add("map-button--location");
	setVisible(true);
	setupMapPopover(popover);

	const dot = document.createElement("div");
	dot.className = "my-location";
	let marker = null;
	/** In meters. */
	let accuracy = 0;
	/** The latest location, null as long as it is not known. */
	let here = null;

	section.querySelectorAll("[data-browser]").forEach((steps) => {
		steps.hidden = steps.dataset.browser !== browserName();
	});

	function showPermission(state) {
		const blocked = state === "denied";
		section.querySelectorAll("[data-permission]").forEach((element) => {
			element.hidden = element.dataset.permission !== state;
		});
		button.classList.toggle("is-blocked", blocked);
		button.title = blocked ? "Standort ist gesperrt" : "Zu meinem Ort";
		button.setAttribute("aria-label", button.title);
		listState.hidden = !blocked;
		mapState.hidden = blocked;
		if (blocked) {
			marker?.remove();
			marker = null;
		} else if (state === "granted" && popover.matches(":popover-open")) {
			popover.hidePopover();
		}
	}

	function showProblem(problem) {
		const [title, text] = PROBLEMS[problem];
		popover.querySelector("#location-problem-title").textContent = title;
		popover.querySelector("#location-problem-text").textContent = text;
		popover.querySelector("a").hidden = problem !== "blocked";
		popover.showPopover();
	}

	/** The circle around the location, in which the user is. */
	function resize() {
		if (marker) {
			dot.style.setProperty("--accuracy", `${(2 * accuracy) / routeMap.metersPerPixel()}px`);
		}
	}

	function showLocation({ coords }) {
		const lngLat = [coords.longitude, coords.latitude];
		accuracy = coords.accuracy;
		marker?.remove();
		marker = routeMap.addMarker(dot, lngLat);
		resize();
		// the scale of the map depends on the latitude, which hardly matters here
		const fitting = map.getZoom() + Math.log2((routeMap.metersPerPixel() * MAX_RADIUS) / Math.max(accuracy, 1));
		routeMap.focus(lngLat, Math.min(Math.max(map.getZoom(), LOCATION_ZOOM), fitting));
	}

	async function findPosition() {
		const position = await new Promise((resolve, reject) => {
			navigator.geolocation.getCurrentPosition(resolve, reject, { maximumAge: MAX_AGE, timeout: TIMEOUT });
		});
		here = { lon: position.coords.longitude, lat: position.coords.latitude };
		return position;
	}

	/** Null if it is not exact enough. */
	const toStart = ({ coords }) => (coords.accuracy > MAX_START_ACCURACY ? null : { lng: coords.longitude, lat: coords.latitude });

	/** Moves the map to the location and returns that, or null after telling what the problem is. */
	async function locate() {
		if (buttons.some(({ disabled }) => disabled)) {
			return null;
		}
		if (popover.matches(":popover-open")) {
			popover.hidePopover();
		}
		buttons.forEach((element) => {
			element.disabled = true;
		});
		try {
			const position = await findPosition();
			showPermission("granted");
			showLocation(position);
			return position;
		} catch ({ code }) {
			if (code !== PERMISSION_DENIED) {
				showProblem("unknown");
				return null;
			}
			// without an answer of the browser the refusal is all that is known
			const state = (await queryPermission())?.state ?? "denied";
			showPermission(state);
			showProblem({ denied: "blocked", prompt: "declined", granted: "system" }[state]);
			return null;
		} finally {
			buttons.forEach((element) => {
				element.disabled = false;
			});
		}
	}

	allowButton.addEventListener("click", () => locate());
	popover.querySelector("a").addEventListener("click", () => popover.hidePopover());
	map.on("zoom", resize);

	showPermission("prompt");
	queryPermission().then((permission) => {
		if (permission) {
			showPermission(permission.state);
			permission.addEventListener("change", () => showPermission(permission.state));
		}
	});

	return {
		/** For a button that starts at the location. Null if that is not possible, then the user knows why. */
		async locateStart() {
			const position = await locate();
			const start = position && toStart(position);
			if (position && !start) {
				showProblem("inexact");
			}
			return start;
		},
		/** Whether the location can be found without a question of the browser. */
		isAllowed: async () => here !== null || (await queryPermission())?.state === "granted",
		/** The location without moving the map or telling about problems. Null if it is not known well enough. */
		findStart: () => findPosition().then(toStart, () => null),
		isHere: (place) => here !== null && place.lon === here.lon && place.lat === here.lat,
	};
}
