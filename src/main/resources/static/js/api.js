/** Calls the backend. Errors carry a message that can be shown to the user. */
async function request(url, options = {}) {
	let response;
	try {
		response = await fetch(url, options);
	} catch (error) {
		if (error.name === "AbortError") {
			throw error;
		}
		throw new Error("Wegelust ist nicht erreichbar. Läuft die Anwendung noch?");
	}
	if (!response.ok) {
		const problem = await response.json().catch(() => ({}));
		const useDetail = [422, 503].includes(response.status) && problem.detail;
		throw new Error(useDetail ? problem.detail : "Das hat nicht geklappt. Bitte die Eingaben prüfen.");
	}
	return response.json();
}

const send = (method, url, body, signal) =>
	request(url, { method, signal, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });

export const calculateRoute = (body, signal) => send("POST", "/api/routes", body, signal);
export const loadTour = (id) => request(`/api/tours/${id}`);
export const loadTourLines = () => request("/api/tours/lines");
export const loadRecordingLines = () => request("/api/recordings/lines");
export const loadRecording = (id) => request(`/api/recordings/${id}`);
export const createTour = (tour) => send("POST", "/api/tours", tour);
export const updateTour = (id, tour) => send("PUT", `/api/tours/${id}`, tour);
export const updateSettings = (settings) => send("PUT", "/api/settings", settings);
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
export const findSuggestions = (body, signal) => send("POST", "/api/suggestions", body, signal);
/** Takes up to about a minute. */
export const findTrips = (body, signal) => send("POST", "/api/trips", body, signal);
export const loadTripProgress = (signal) => request("/api/trips/progress", { signal });
export const cancelTrips = () => request("/api/trips", { method: "DELETE" });
