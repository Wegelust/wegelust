import { call } from "./api.js";
import { panelMessage } from "./reachability.js";
import { blowFrom } from "./seasonal-breeze.js";

/** How long it is visible that a link has been copied. */
const COPIED_MILLIS = 2000;

const STATES = { true: "Öffentlicher Link", false: "Nur du" };

/**
 * The section of a tour or a ride where its public link is created and ended, and the links in the list of everything that is
 * shared. What others see can also be changed later, that is saved at once and the link stays the same. `onChange` is called
 * when a link has been created or ended. Has to be set up before what handles all other forms of the panel.
 */
export function setupShare(panel, { onChange }) {
	/** Changes are sent one after the other, so that the last one counts. */
	let sending = Promise.resolve();
	let copied = null;

	/** Start and end can be chosen together or on their own. */
	function showChoice(section) {
		const form = section.querySelector("#share-form");
		const { showStart, showEnd } = form.elements;
		const both = form.querySelector("[data-share-both]");
		both.checked = showStart.checked && showEnd.checked;
		both.indeterminate = showStart.checked !== showEnd.checked;
		const samePlace = form.querySelector("[data-share-same-place]");
		if (samePlace) {
			samePlace.hidden = !both.indeterminate;
		}
	}

	async function load(url, options = {}) {
		const response = await call(url, { cache: "no-store", ...options });
		if (!response.ok) {
			throw new Error(response.status === 404 ? "Diese Strecke gibt es nicht mehr." : "Das hat nicht geklappt. Versuche es noch einmal.");
		}
		return new DOMParser().parseFromString(await response.text(), "text/html").querySelector("#share-content");
	}

	function show(section, element) {
		const hadFocus = section.contains(document.activeElement);
		section.querySelector("#share-content").replaceWith(element);
		showChoice(section);
		const isShared = element.dataset.shared === "true";
		const state = section.querySelector("[data-share-state]");
		state.textContent = STATES[isShared];
		state.classList.toggle("share__state--public", isShared);
		document.body.dataset.shares = element.dataset.shares;
		onChange();
		if (hadFocus) {
			// a new link is there to be copied
			(element.querySelector("[data-copy-link]") ?? section.querySelector("summary")).focus({ preventScroll: true });
		}
	}

	function showProblem(section, message) {
		section.querySelector("[data-share-problem]")?.remove();
		if (message) {
			const text = document.createElement("p");
			text.className = "message message--error";
			text.setAttribute("role", "alert");
			text.dataset.shareProblem = "";
			text.textContent = message;
			section.querySelector("#share-content").prepend(text);
		}
	}

	/** The section stays as it is after a `change` that worked, so that the focus stays as well. */
	function send(section, form, change = false) {
		const body = new URLSearchParams(new FormData(form));
		sending = sending.then(async () => {
			try {
				const element = await load(form.action, { method: "POST", body });
				// something else may have been opened in the meantime
				if (!section.isConnected) {
					return;
				}
				if (!change || element.querySelector("[data-share-problem]")) {
					show(section, element);
				} else {
					showProblem(section, null);
				}
			} catch (error) {
				// what is chosen must not differ from what others see
				const element = change ? await load(section.dataset.share).catch(() => null) : null;
				if (section.isConnected) {
					if (element) {
						show(section, element);
					}
					showProblem(section, panelMessage(error, change ? "Nicht gespeichert." : ""));
				}
			}
		});
	}

	/** Returns whether that worked. */
	async function copyLink(copyButton) {
		const announcement = panel.querySelector("[data-copy-status]");
		announcement.textContent = "";
		try {
			await navigator.clipboard.writeText(copyButton.dataset.copyLink);
		} catch {
			return false;
		}
		announcement.textContent = "Link kopiert";
		// only the last one is in the clipboard
		panel.querySelectorAll(".is-copied").forEach((other) => other.classList.remove("is-copied"));
		copyButton.classList.add("is-copied");
		clearTimeout(copied);
		copied = setTimeout(() => copyButton.classList.remove("is-copied"), COPIED_MILLIS);
		blowFrom(copyButton);
		return true;
	}

	async function copyFromList(copyButton) {
		const problem = document.querySelector("#tours-error");
		problem.hidden = true;
		if (!await copyLink(copyButton)) {
			problem.textContent = "Der Link ließ sich nicht kopieren. Öffne die Tour und kopiere ihn unter „Teilen“.";
			problem.hidden = false;
		}
	}

	async function copyFromSection(section, copyButton) {
		if (!await copyLink(copyButton)) {
			// ready to be copied with the keyboard
			section.querySelector("#share-link")?.select();
		}
	}

	panel.addEventListener("click", ({ target }) => {
		const section = target.closest("[data-share]");
		const copyButton = target.closest("[data-copy-link]");
		const more = target.closest("[data-share-more]");
		if (copyButton) {
			if (section) {
				copyFromSection(section, copyButton);
			} else {
				copyFromList(copyButton);
			}
		} else if (more) {
			const choice = section.querySelector("#share-ends");
			choice.hidden = !choice.hidden;
			more.setAttribute("aria-expanded", !choice.hidden);
			more.textContent = choice.hidden ? "Einzeln" : "Weniger";
		}
	});
	// the box for both can not be half checked without a script
	panel.addEventListener("toggle", ({ target }) => target.matches("[data-share]") && showChoice(target), true);
	panel.addEventListener("change", ({ target }) => {
		const { form } = target;
		if (form?.id !== "share-form") {
			return;
		}
		const section = target.closest("[data-share]");
		if (target.matches("[data-share-both]")) {
			form.elements.showStart.checked = target.checked;
			form.elements.showEnd.checked = target.checked;
		}
		showChoice(section);
		if (section.querySelector("#share-content").dataset.shared === "true") {
			send(section, form, true);
		}
	});
	panel.addEventListener("submit", (event) => {
		const section = event.target.closest("[data-share]");
		if (!section) {
			return;
		}
		event.preventDefault();
		// only the section changes, not the whole panel
		event.stopImmediatePropagation();
		if (!event.target.dataset.confirm || confirm(event.target.dataset.confirm)) {
			send(section, event.target);
		}
	});
}
