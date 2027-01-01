const CHECK_MILLIS = 3000;
const TIMEOUT_MILLIS = 10_000;

const listeners = [];
let reachable = true;
/** The first result of the check that is running, null if there is none. */
let firstCheck = null;

/** The proxy answers with these if Wegelust itself does not, for example while it is being updated. */
export const isFromProxy = ({ status }) => status === 502 || status === 504;

const pause = (millis) => new Promise((resolve) => setTimeout(resolve, millis));

async function check() {
	const response = await fetch("/api/session", {
		cache: "no-store", headers: { "X-Requested-With": "fetch" }, signal: AbortSignal.timeout(TIMEOUT_MILLIS),
	}).catch(() => null);
	const isReachable = Boolean(response) && !isFromProxy(response);
	if (isReachable !== reachable) {
		reachable = isReachable;
		listeners.forEach((listener) => listener(reachable));
	}
	return reachable;
}

async function checkUntilReachable() {
	await firstCheck;
	while (!reachable) {
		await pause(CHECK_MILLIS);
		await check();
	}
	firstCheck = null;
}

/** `listener` is called with false when Wegelust can not be reached, and with true as soon as it can be again. */
export function watchReachability(listener) {
	listeners.push(listener);
}

/**
 * The error of a request without an answer. That may have been only this one, so it is checked before anything is told.
 * Nothing is checked on pages without a place to tell it.
 */
export async function unreachableError() {
	const error = new Error("Wegelust ist nicht erreichbar. Versuche es gleich noch einmal.");
	if (listeners.length > 0) {
		if (!firstCheck) {
			firstCheck = check();
			checkUntilReachable();
		}
		await firstCheck;
		error.isTold = !reachable;
	}
	return error;
}

/** What a panel says about an error. Nothing if it is already told next to the navigation. */
export const panelMessage = (error) => (error.isTold ? "" : error.message);
