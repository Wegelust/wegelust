import { askToSignIn, endForOtherUser } from "./sign-in.js";

/** It changes with every login, also in another tab. */
const csrfToken = () => document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1] ?? "";

/** Fetches something from Wegelust itself. Errors carry a message that can be shown to the user. */
export async function call(url, options = {}) {
	let response;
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
		throw new Error("Wegelust ist nicht erreichbar. Versuche es gleich noch einmal.");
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

async function request(url, options = {}) {
	const response = await call(url, options);
	if (!response.ok) {
		const problem = await response.json().catch(() => ({}));
		const useDetail = [409, 422, 503].includes(response.status) && problem.detail;
		throw new Error(useDetail ? problem.detail : "Das hat nicht geklappt. Bitte die Eingaben prüfen.");
	}
	return response.json();
}

const send = (method, url, body, signal) =>
	request(url, { method, signal, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });

export const calculateRoute = (body, signal) => send("POST", "/api/routes", body, signal);
export const loadTour = (id) => request(`/api/tours/${id}`);
/** A new route along an imported tour or a ride, which has the given path. */
export const createDraft = (path) =>
	request(path.replace("/touren", "/api/tours").replace("/aufzeichnungen", "/api/recordings") + "/draft", { method: "POST" });
export const loadTourLines = () => request("/api/tours/lines");
export const loadRecordingLines = () => request("/api/recordings/lines");
export const loadRecording = (id) => request(`/api/recordings/${id}`);
export const createTour = (tour) => send("POST", "/api/tours", tour);
export const updateTour = (id, tour) => send("PUT", `/api/tours/${id}`, tour);
export const updateSettings = (settings) => send("PUT", "/api/settings", settings);
export const updateMapSettings = (settings) => send("PUT", "/api/settings/map", settings);
/** Also arrives if the page is left right afterwards. */
export const saveRemembered = (part, values) => request(`/api/remembered/${part}`, {
	method: "PUT", keepalive: true, headers: { "Content-Type": "application/json" }, body: JSON.stringify(values),
});
export function previewImport(file) {
	const body = new FormData();
	body.append("file", file);
	return request("/api/import/preview", { method: "POST", body });
}
/** Counts only rides with this bike, or all without one. */
export const loadHeatmap = (bike) => request(bike ? `/api/heatmap?bike=${bike}` : "/api/heatmap");
export const findPois = (body, signal) => send("POST", "/api/pois", body, signal);
export const loadHighlights = () => request("/api/highlights", { cache: "no-store" });
/** Those of others, and for admins what they should check. */
export const loadSharedHighlights = () => request("/api/highlights/shared", { cache: "no-store" });
export const reportHighlight = (key, text) =>
	request(`/api/highlights/${key}/report`, { method: "POST", body: new URLSearchParams({ text }) });
export const createHighlight = (highlight) => send("POST", "/api/highlights", highlight);
export const editHighlight = (key, texts) => send("PUT", `/api/highlights/${key}`, texts);
/** The decision may come with a position, or with the id of the place it is now. */
export const decideHighlight = (key, decision) =>
	request(`/api/highlights/${key}/decision`, { method: "POST", body: new URLSearchParams(decision) });
export function addHighlightPicture(key, file) {
	const body = new FormData();
	body.append("file", file);
	return request(`/api/highlights/${key}/pictures`, { method: "POST", body });
}
export const deleteHighlightPicture = (key, picture) => request(`/api/highlights/${key}/pictures/${picture}`, { method: "DELETE" });
export const deleteHighlight = (key) => request(`/api/highlights/${key}`, { method: "DELETE" });
export const findSuggestions = (body, signal) => send("POST", "/api/suggestions", body, signal);
/** Takes up to about a minute, or longer if others are searching. */
export const findTrips = (body, signal) => send("POST", "/api/trips", body, signal);
/** Of the suggestions or trips. The step is "WAITING" as long as others are searching. */
export const loadSearchProgress = (signal) => request("/api/searches/progress", { signal });
export const stopSearch = () => request("/api/searches", { method: "DELETE" });
