import { isFromProxy, unreachableError } from "./reachability.js";
import { askToSignIn, endForOtherUser } from "./sign-in.js";

/** It changes with every login, also in another tab. */
const csrfToken = () => document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1] ?? "";

/** Fetches something from Wegelust itself. Errors carry a message that can be shown to the user. */
export async function call(url, options = {}) {
	let response = null;
	try {
		response = await fetch(url, {
			...options,
			headers: {
				...options.headers, "X-Requested-With": "fetch", "X-XSRF-TOKEN": decodeURIComponent(csrfToken()),
				// whose page this is, because somebody else may have signed in since then
				...(document.body.dataset.user && { "X-User": document.body.dataset.user }),
			},
		});
	} catch (error) {
		if (error.name === "AbortError") {
			throw error;
		}
	}
	if (!response || isFromProxy(response)) {
		const error = await unreachableError();
		// something else may have been started in the meantime
		options.signal?.throwIfAborted();
		throw error;
	}
	if (response.status === 401) {
		askToSignIn();
		throw new Error("Du bist nicht mehr angemeldet. Melde dich an und versuche es noch einmal.");
	}
	if (response.status === 412) {
		endForOtherUser();
		throw new Error("Inzwischen ist jemand anderes angemeldet.");
	}
	return response;
}

async function answer(response) {
	if (!response.ok) {
		const problem = await response.json().catch(() => ({}));
		const useDetail = [409, 422, 503].includes(response.status) && problem.detail;
		throw new Error(useDetail ? problem.detail : "Das hat nicht geklappt. Bitte die Eingaben prüfen.");
	}
	return response.json();
}

const request = async (url, options = {}) => answer(await call(url, options));

const send = (method, url, body, signal) =>
	request(url, { method, signal, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });

/** Not `randomUUID`, which only exists with HTTPS. */
const randomId = () => [...crypto.getRandomValues(new Uint8Array(16))].map((byte) => byte.toString(16).padStart(2, "0")).join("");

/** The server does not notice when a request is aborted, so it is told to stop calculating. */
export async function calculateRoute(body, signal) {
	signal?.throwIfAborted();
	const id = randomId();
	const stop = () => request(`/api/routes/${id}`, { method: "DELETE", keepalive: true }).catch(() => {});
	signal?.addEventListener("abort", stop, { once: true });
	try {
		return await send("POST", "/api/routes", { ...body, id }, signal);
	} finally {
		signal?.removeEventListener("abort", stop);
	}
}
export const loadTour = (id) => request(`/api/tours/${id}`);
export const isTourShared = async (id) => (await request(`/api/shares/tours/${id}`)).shared;
/** A new route along an imported tour or a ride, which has the given path. */
export const createDraft = (path) =>
	request(path.replace("/touren", "/api/tours").replace("/aufzeichnungen", "/api/recordings") + "/draft", { method: "POST" });
/** The path is that of a tour or a ride. They are null as long as they still have to be found. */
export const loadSurfaces = (path) =>
	request(`${path.replace("/touren", "/api/tours").replace("/aufzeichnungen", "/api/recordings")}/surfaces`);

/** The lines of all tours are large, so they are kept and only sent again after they have changed. */
function keptLines(url) {
	let kept = null;
	return {
		/** Those of the last time, null if there are none. They may be outdated. */
		known: () => kept?.data ?? null,
		/** The same object as before if nothing has changed. */
		async load() {
			const response = await call(url, { cache: "no-store", headers: kept ? { "If-None-Match": kept.tag } : {} });
			if (response.status !== 304) {
				const data = await answer(response);
				kept = { tag: response.headers.get("ETag"), data };
			}
			return kept.data;
		},
	};
}
export const tourLines = keptLines("/api/tours/lines");
export const recordingLines = keptLines("/api/recordings/lines");
export const sharedLines = keptLines("/api/shares/lines");
export const loadRecording = (id) => request(`/api/recordings/${id}`);
export const createTour = (tour) => send("POST", "/api/tours", tour);
export const updateTour = (id, tour) => send("PUT", `/api/tours/${id}`, tour);
export const updateSettings = (settings) => send("PUT", "/api/settings", settings);
export const updateWeatherSettings = (enabled) => send("PUT", "/api/settings/weather", { enabled });
/** When the rider is where, and what matters there. */
export const loadRideAdvice = (body, signal) => send("POST", "/api/ride-advice", body, signal);
/** The weather around a route, hour by hour. */
export const loadWeatherArea = (body, signal) => send("POST", "/api/weather-area", body, signal);
export const updateMapSettings = (settings) => send("PUT", "/api/settings/map", settings);
/** Also arrives if the page is left right afterwards. */
export const saveRemembered = (part, values) => request(`/api/remembered/${part}`, {
	method: "PUT", keepalive: true, headers: { "Content-Type": "application/json" }, body: JSON.stringify(values),
});
export const loadAchievements = () => request("/api/achievements");
export function previewImport(file) {
	const body = new FormData();
	body.append("file", file);
	return request("/api/import/preview", { method: "POST", body });
}
/** Counts only rides with this bike, or all without one. */
export const loadHeatmap = (bike) => request(bike ? `/api/heatmap?bike=${bike}` : "/api/heatmap");
/** Where there are places: the regions with their bounds, and the area of all together. */
export const loadCoveredArea = () => request("/api/regions/covered");
/** Addresses and places with this name, the best ones first. */
export const searchPlaces = (body, signal) => send("POST", "/api/places", body, signal);
/** The home of the user, and where their rides often start and end. */
export const loadFrequentPlaces = () => request("/api/places/frequent");
/** Where the user lives. Each change answers with what is known afterwards. */
export const loadHome = () => request("/api/home");
export const enterHome = ({ lon, lat, address }) => send("PUT", "/api/home", { lon, lat, address });
/** From now on it is recognized from the rides again. */
export const forgetHome = () => request("/api/home", { method: "DELETE" });
/** The user has not moved to this place, although most rides start there now. */
export const rejectHome = ({ lon, lat }) => send("PUT", "/api/home/rejected", { lon, lat });
/** Those along a route. */
export const findSupplies = (body, signal) => send("POST", "/api/pois/supplies", body, signal);
/** Those along a route, and what is offered for a night anywhere on it. */
export const findLodgings = (body, signal) => send("POST", "/api/pois/lodgings", body, signal);
/** Where the nights of a trip can be moved to. */
export const findNightMoves = (body, signal) => send("POST", "/api/pois/nights", body, signal);
/** Those in a part of the map, at most 1000. The best ones come first, and only some of them are `listed`. */
export const findPoisInArea = (body, signal) => send("POST", "/api/pois/area", body, signal);
export const findSuggestions = (body, signal) => send("POST", "/api/suggestions", body, signal);
/** Other ways for a section of a route. */
export const findAlternatives = (body, signal) => send("POST", "/api/alternatives", body, signal);
/** Takes up to about a minute, or longer if others are searching. */
export const findTrips = (body, signal) => send("POST", "/api/trips", body, signal);
/** Of the suggestions or trips. The step is "WAITING" as long as others are searching. */
export const loadSearchProgress = (signal) => request("/api/searches/progress", { signal });
export const stopSearch = () => request("/api/searches", { method: "DELETE" });
