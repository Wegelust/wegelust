const CHECK_MILLIS = 3000;
const TIMEOUT_MILLIS = 10_000;

const listeners = [];
/** Why Wegelust can not be reached, "OFFLINE" or "UNREACHABLE". Null if it can be. */
let problem = null;
/** Ends with the first result of the check that is running. Null if there is none. */
let firstCheck = null;

/** The proxy answers with these if Wegelust itself does not, for example while it is being updated. */
export const isFromProxy = ({ status }) => status === 502 || status === 504;

/** Ends earlier when the browser is online again. */
const pause = (millis) => new Promise((resolve) => {
	const timer = setTimeout(end, millis);
	function end() {
		clearTimeout(timer);
		window.removeEventListener("online", end);
		resolve();
	}
	window.addEventListener("online", end);
});

function setProblem(newProblem) {
	if (newProblem !== problem) {
		problem = newProblem;
		listeners.forEach((listener) => listener(problem));
	}
}

async function check() {
	if (!navigator.onLine) {
		setProblem("OFFLINE");
		return;
	}
	const response = await fetch("/api/session", {
		cache: "no-store", headers: { "X-Requested-With": "fetch" }, signal: AbortSignal.timeout(TIMEOUT_MILLIS),
	}).catch(() => null);
	const isReachable = Boolean(response) && !isFromProxy(response);
	// the connection may have been lost in the meantime
	setProblem(!navigator.onLine ? "OFFLINE" : isReachable ? null : "UNREACHABLE");
}

async function checkUntilReachable() {
	await firstCheck;
	while (problem) {
		await pause(CHECK_MILLIS);
		await check();
	}
	firstCheck = null;
}

function startChecking() {
	if (!firstCheck) {
		firstCheck = check();
		checkUntilReachable();
	}
	return firstCheck;
}

/** `listener` is called with "OFFLINE" or "UNREACHABLE" when Wegelust can not be reached, and with null as soon as it can be again. */
export function watchReachability(listener) {
	listeners.push(listener);
}

function goOffline() {
	setProblem("OFFLINE");
	startChecking();
}

/** Tells at once when the browser is offline, without waiting for a request to fail. Called when all listeners are there. */
export function watchConnection() {
	window.addEventListener("offline", goOffline);
	if (!navigator.onLine) {
		goOffline();
	}
}

/**
 * The error of a request without an answer. That may have been only this one, so it is checked before anything is told.
 * Nothing is checked on pages without a place to tell it.
 */
export async function unreachableError() {
	const error = new Error("Wegelust ist nicht erreichbar. Versuche es gleich noch einmal.");
	if (listeners.length > 0) {
		await startChecking();
		error.isTold = problem !== null;
	}
	return error;
}

/**
 * What a panel says about an error. If it is already told next to the navigation, only the `consequence`, in case there is one
 * that can not be seen otherwise.
 */
export const panelMessage = (error, consequence = "") => (error.isTold ? consequence : error.message);
