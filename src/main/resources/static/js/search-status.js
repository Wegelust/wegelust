import { loadSearchProgress } from "./api.js";
import { watchReachability } from "./reachability.js";

const PROBLEMS = {
	OFFLINE: { title: "Dein Browser ist offline", text: "Prüfe deine Internetverbindung" },
	UNREACHABLE: { title: "Wegelust ist nicht erreichbar", text: "Die Verbindung wird weiter geprüft" },
};
const POLL_MILLIS = 1000;
/** A shorter wait is not worth telling. */
const MIN_WAIT_SECONDS = 5;
/** Without a good estimate it is told when the search has already waited for so long. */
const MAX_SILENT_SECONDS = 3;
/** Whatever appears can be read. */
const MIN_VISIBLE_MILLIS = 3000;

/** Only an estimate, so it does not pretend to be precise. */
function about(seconds) {
	if (seconds < MIN_WAIT_SECONDS) {
		return "gleich fertig";
	}
	return seconds < 90 ? `etwa ${Math.max(10, Math.round(seconds / 10) * 10)} s` : `etwa ${Math.round(seconds / 60)} min`;
}

function describe({ ahead, remainingSeconds }) {
	if (ahead === 0) {
		return "Deine Suche beginnt gleich";
	}
	return `${ahead === 1 ? "Vor dir läuft eine Suche" : `Vor dir sind ${ahead} Suchen`}, ${about(remainingSeconds)}`;
}

/**
 * Tells next to the navigation that a search has to wait for those of others, also while something else is planned. There is
 * only one, because a new search of the same user replaces the previous one. The same box tells when Wegelust can not be
 * reached or the browser is offline, which is more important.
 */
export function createSearchStatus() {
	const box = document.querySelector("#search-status");
	const title = document.querySelector("#search-status-title");
	const detail = document.querySelector("#search-status-detail");
	const bar = document.querySelector("#search-status-bar");
	const button = document.querySelector("#search-status-cancel");
	/** The search that is followed, null if there is none. */
	let current = null;
	/** What is told about it, null as long as it does not have to wait. */
	let waiting = null;
	/** Why Wegelust can not be reached, null if it can be. */
	let problem = null;

	function show() {
		// what is told stays while the box fades out
		if (!problem && !waiting) {
			box.hidden = true;
			return;
		}
		box.classList.toggle("search-status--unreachable", Boolean(problem));
		button.hidden = Boolean(problem);
		bar.hidden = Boolean(problem);
		title.textContent = problem ? PROBLEMS[problem].title : "Du bist in der Warteschlange";
		detail.textContent = problem ? PROBLEMS[problem].text : waiting.text;
		if (!problem) {
			bar.value = waiting.progress;
		}
		box.hidden = false;
	}

	function setWaiting(newWaiting) {
		waiting = newWaiting;
		show();
	}

	watchReachability((newProblem) => {
		problem = newProblem;
		show();
	});

	const pause = (millis) => new Promise((resolve) => setTimeout(resolve, millis));

	button.addEventListener("click", () => current?.onCancel());

	return {
		/** Follows a search until it begins. `onCancel` is called if the user does not want to wait. Returns how to end that earlier. */
		follow(signal, onCancel) {
			const search = { onCancel };
			current = search;
			setWaiting(null);
			let shownAt = null;

			function end() {
				if (current === search) {
					current = null;
					setWaiting(null);
				}
			}

			async function run() {
				while (true) {
					await pause(POLL_MILLIS);
					// only a hint, the search tells about problems itself
					const progress = current === search && !signal.aborted ? await loadSearchProgress(signal).catch(() => ({})) : {};
					if (current !== search || signal.aborted) {
						return;
					}
					if (progress.step === "WAITING") {
						if (shownAt !== null || progress.remainingSeconds >= MIN_WAIT_SECONDS || progress.elapsedSeconds >= MAX_SILENT_SECONDS) {
							shownAt ??= performance.now();
							setWaiting({
								text: describe(progress),
								progress: progress.elapsedSeconds / Math.max(1, progress.elapsedSeconds + progress.remainingSeconds),
							});
						}
					} else if (progress.step) {
						if (shownAt !== null) {
							setWaiting({ text: "Deine Suche beginnt jetzt", progress: 1 });
							await pause(Math.max(0, MIN_VISIBLE_MILLIS - (performance.now() - shownAt)));
						}
						end();
						return;
					}
				}
			}

			run();
			return end;
		},
	};
}
