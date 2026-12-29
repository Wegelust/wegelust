import { saveRemembered } from "./api.js";

/** What the user has chosen last: `map`, `start` of round trips and the form of a `trip`. */
export const remembered = JSON.parse(document.body.dataset.remembered);
/** One after the other, so that an older choice never replaces a newer one. */
let saving = Promise.resolve();

/** Changes some values of one part, the others stay. */
export function remember(part, changes) {
	const values = { ...remembered[part], ...changes };
	remembered[part] = values;
	saving = saving.then(() => saveRemembered(part, values)).catch((error) => {
		// the choice still applies to this page, so there is no need to disturb the user
		console.warn(`Could not remember "${part}"`, error);
	});
}
