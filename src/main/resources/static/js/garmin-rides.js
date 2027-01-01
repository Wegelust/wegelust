import { call } from "./api.js";
import { panelMessage, watchReachability } from "./reachability.js";

const URL = "/api/import/garmin";
const REFRESH_MILLIS = 3000;
const RUNNING = ["COUNTING", "LOADING"];

const rides = (count) => count === 1 ? "1 neue Fahrt" : `${count} neue Fahrten`;

function describeRest(seconds) {
	if (seconds < 50) {
		return "weniger als eine Minute";
	}
	const minutes = Math.round(seconds / 60);
	return minutes <= 1 ? "etwa eine Minute" : `etwa ${minutes} Minuten`;
}

function describeProgress({ state, total, done, secondsLeft }) {
	if (state === "COUNTING") {
		return "Suche neue Fahrten …";
	}
	return done === 0
		? `${rides(total)}, das dauert ${describeRest(secondsLeft)}.`
		: `${done} von ${total} Fahrten importiert, noch ${describeRest(secondsLeft)}.`;
}

function describeResult({ state, imported, replaced, duplicates }) {
	const parts = [
		imported > 0 && `${imported} neu`,
		replaced > 0 && `${replaced} durch die bessere Aufzeichnung ersetzt`,
		duplicates > 0 && `${duplicates} schon vorhanden`,
	].filter(Boolean);
	const start = { DONE: "Fertig", STOPPED: "Abgebrochen", FAILED: "Bis dahin importiert" }[state];
	return `${start}: ${parts.length > 0 ? parts.join(", ") : "keine neuen Fahrten"}.`;
}

/** Fetches rides from Garmin Connect. It continues on the server, also if this page is closed. */
export function setupGarminRides(block, onImported) {
	const find = (name) => block.querySelector(`[data-garmin="${name}"]`);
	const start = find("start");
	const stop = find("stop");
	let timer = null;
	let running = false;
	let lastFetched = null;
	/** Counts requests, to ignore the answer of an older one. */
	let requests = 0;

	function showProblem(message, failed = [], keyRejected = false) {
		const problem = find("problem");
		problem.replaceChildren(message ?? "");
		if (keyRejected) {
			const link = document.createElement("a");
			link.href = "/einstellungen/dienste#garmin";
			link.textContent = "API-Key erneuern";
			problem.append(" ", link);
		}
		if (failed.length > 0) {
			const list = document.createElement("ul");
			list.append(...failed.map((name) => {
				const item = document.createElement("li");
				item.textContent = name;
				return item;
			}));
			problem.append(message ? " " : "", "Nicht lesbar:", list);
		}
		problem.hidden = !message && failed.length === 0;
	}

	function show({ connected, lastFetchedAt, progress }) {
		const wasRunning = running;
		running = RUNNING.includes(progress?.state);
		lastFetched = lastFetchedAt;
		if (running && !wasRunning) {
			// it may have been started before the page was loaded
			block.open = true;
		}
		find("connect").hidden = connected;
		find("hint").textContent = lastFetchedAt
			? `Importiert alle Radfahrten, die noch nicht in Wegelust sind. Zuletzt am ${lastFetchedAt}.`
			: "Importiert alle Radfahrten, die noch nicht in Wegelust sind. Beim ersten Mal kann das einige Minuten dauern.";
		start.disabled = !connected;
		start.hidden = running;
		stop.hidden = !running;
		stop.disabled = false;
		find("progress").hidden = !running;
		if (running) {
			find("progress-text").textContent = describeProgress(progress);
			const bar = find("bar");
			if (progress.state === "LOADING") {
				bar.max = Math.max(progress.total, 1);
				bar.value = progress.done;
			} else {
				bar.removeAttribute("value");
			}
		}
		const result = find("result");
		const fetched = progress && progress.imported + progress.replaced + progress.duplicates > 0;
		result.hidden = !progress || running || (progress.state === "FAILED" && !fetched);
		result.textContent = result.hidden ? "" : describeResult(progress);
		showProblem(running ? null : progress?.problem, running ? [] : progress?.failed, !running && progress?.keyRejected);
		if (wasRunning && !running && progress && progress.imported + progress.replaced > 0) {
			onImported();
		}
		clearTimeout(timer);
		if (running) {
			timer = setTimeout(() => request("GET"), REFRESH_MILLIS);
		}
	}

	/** Whether Wegelust could not be reached. The import may still be running there. */
	let isInterrupted = false;

	async function request(method) {
		const current = ++requests;
		isInterrupted = false;
		clearTimeout(timer);
		try {
			const response = await call(URL, { method, cache: "no-store" });
			if (!response.ok) {
				throw new Error("Das hat nicht geklappt. Versuche es gleich noch einmal.");
			}
			const status = await response.json();
			if (current === requests) {
				show(status);
			}
		} catch (error) {
			if (current === requests) {
				start.hidden = false;
				start.disabled = false;
				stop.hidden = true;
				find("progress").hidden = true;
				isInterrupted = Boolean(error.isTold);
				showProblem(panelMessage(error));
			}
		}
	}

	watchReachability((problem) => {
		if (!problem && isInterrupted) {
			request("GET");
		}
	});

	start.addEventListener("click", () => {
		// the answer takes up to three seconds, and may already be the result
		show({ connected: true, lastFetchedAt: lastFetched, progress: { state: "COUNTING" } });
		request("POST");
	});
	stop.addEventListener("click", () => {
		stop.disabled = true;
		request("DELETE");
	});

	return {
		/** The key may have been entered, or the fetch has gone on since the page was open the last time. */
		open() {
			request("GET");
		},
	};
}
