import { call } from "./api.js";
import { copyTo, drivesSupported, openGarmin } from "./garmin-drive.js";
import { panelMessage } from "./reachability.js";

/** Of the name of the tour. Together with its number it is unique, so that copying a tour again replaces it. */
const MAX_NAME = 40;

async function loadCourse(url) {
	const response = await call(url, { cache: "no-store" });
	if (!response.ok) {
		throw new Error("Die Strecke lässt sich nicht laden.");
	}
	return response.arrayBuffer();
}

const fileNameOf = ({ garminCourse, name }) =>
	`${name.replace(/[^\p{L}\p{N} _-]/gu, "_").slice(0, MAX_NAME).trim()}_wegelust-${garminCourse.match(/\d+/)[0]}.fit`;

/** Copies a tour to the Garmin that is connected with a cable, when its button is clicked. */
export function setupGarminSync(panel) {
	let running = false;

	async function sync(button) {
		const message = button.parentElement.querySelector("[data-garmin-message]");
		const show = (text, failed = false) => {
			message.textContent = text;
			message.classList.toggle("message--error", failed);
			message.hidden = !text;
		};
		const url = button.dataset.garminCourse;
		if (!drivesSupported()) {
			location.assign(url);
			show("Dieser Browser kann nicht auf das Gerät schreiben, Chrome schon. Die Datei wird stattdessen heruntergeladen. "
				+ "Sie gehört auf dem Gerät in den Ordner Garmin/NewFiles.");
			return;
		}
		running = true;
		button.disabled = true;
		show("");
		try {
			const directory = await openGarmin();
			await copyTo(directory, fileNameOf(button.dataset), await loadCourse(url));
			show("Kopiert. Jetzt das Gerät auswerfen und das Kabel abziehen, danach steht die Tour unter Navigation → Strecken.");
		} catch (error) {
			// the user has closed the choice of the drive
			if (error.name !== "AbortError") {
				console.error(error);
				show(error instanceof DOMException ? "Auf das Gerät lässt sich nicht schreiben. Ist es noch angeschlossen?" : panelMessage(error), true);
			}
		} finally {
			running = false;
			button.disabled = false;
		}
	}

	panel.addEventListener("click", ({ target }) => {
		const button = target.closest("[data-garmin-course]");
		if (button && !running) {
			sync(button);
		}
	});
}
