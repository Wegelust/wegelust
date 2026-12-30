import { call } from "./api.js";
import { formatAscent, formatKilometers, formatSpeed } from "./format.js";
import { choiceOf, option } from "./import-files.js";
import { readKomootFolder } from "./komoot-export.js";
import { averageSpeed } from "./ride-speed.js";

const URL = "/api/import/komoot";
/** The server answers only so many requests per minute. */
const RETRY_MILLIS = 10_000;

class StorageFull extends Error {}

/** SHA-256, or null if the page has not been loaded in a secure way. */
async function hashOf(file) {
	if (!crypto.subtle) {
		return null;
	}
	const digest = await crypto.subtle.digest("SHA-256", await file.arrayBuffer());
	return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

function pause(signal) {
	return new Promise((resolve) => {
		const timer = setTimeout(resolve, RETRY_MILLIS);
		signal.addEventListener("abort", () => {
			clearTimeout(timer);
			resolve();
		}, { once: true });
	});
}

async function send(url, values, signal) {
	for (;;) {
		signal.throwIfAborted();
		const body = new FormData();
		Object.entries(values).forEach(([name, value]) => body.append(name, value));
		const response = await call(url, { method: "POST", body, signal });
		if (response.status === 413) {
			return { outcome: "UNREADABLE", pictures: [] };
		}
		if (response.ok) {
			const result = await response.json();
			if (result.outcome === "FULL") {
				throw new StorageFull("Dein Speicherplatz ist voll. Lösche Touren, Aufzeichnungen oder Bilder, die du nicht mehr brauchst.");
			}
			return result;
		}
		if (response.status !== 429) {
			throw new Error("Das hat nicht geklappt. Importiere den Ordner noch einmal, dann geht es dort weiter.");
		}
		await pause(signal);
	}
}

const count = (number, one, many) => (number === 1 ? `1 ${one}` : `${number} ${many}`);

/**
 * Imports a folder that komootgpx has exported. The browser reads it and sends one tour after the other, so nothing has to be
 * repeated after an interruption. The folder is chosen in `block`, its tours are shown in `page`.
 *
 * `onRead` is told whether there are tours to show after a folder has been read. `onImported` is called when something new
 * has arrived.
 */
export function setupKomootImport(block, page, { onRead, onImported }) {
	const find = (name) => block.querySelector(`[data-komoot="${name}"]`) ?? page.querySelector(`[data-komoot="${name}"]`);
	const folder = find("folder");
	const list = find("list");
	const start = find("start");
	/** What is in the folder, with paths. */
	let files = [];
	let tours = [];
	let running = null;
	/** Counts choices, to ignore a folder that has been replaced while it was read. */
	let choices = 0;

	const selected = () => tours.filter(({ chosen }) => chosen.checked);

	function showMessage(name, ...content) {
		find(name).replaceChildren(...content);
		find(name).hidden = content.length === 0;
	}

	function showCount() {
		const number = selected().length;
		start.textContent = number === 0 ? "Importieren" : `${count(number, "Tour", "Touren")} importieren`;
		start.disabled = number === 0 || Boolean(running);
		if (!running && !find("selection").hidden) {
			showState("Touren auswählen", `${number} von ${tours.length} ausgewählt`);
		}
	}

	/** The link to the page tells what is going on there. */
	function showState(title, detail) {
		find("state").textContent = title;
		find("state-detail").textContent = detail;
	}

	function createItem(tour, known) {
		const item = document.createElement("li");
		item.className = "import-files__item";
		const label = document.createElement("label");
		label.className = "check import-files__name";
		const chosen = document.createElement("input");
		chosen.type = "checkbox";
		// what has been deleted here only comes back if that is wanted
		chosen.checked = !known?.deleted;
		label.append(chosen, ` ${tour.name}`);
		const detail = document.createElement("span");
		detail.className = "hint";
		const showDetail = (speed) => {
			detail.textContent = [
				tour.distanceMeters !== null && formatKilometers(tour.distanceMeters),
				tour.ascentMeters !== null && formatAscent(tour.ascentMeters),
				speed && `Ø ${formatSpeed(speed)}`,
				tour.pictures.length > 0 && count(tour.pictures.length, "Bild", "Bilder"),
				known && (known.deleted ? "in Wegelust gelöscht" : "schon importiert"),
			].filter(Boolean).join(", ");
		};
		showDetail(null);
		const switches = document.createElement("div");
		switches.className = "import-files__choices";
		switches.append(
			choiceOf(`${tour.name}: Art`, option(`komoot-type-${tour.id}`, "RIDDEN", "Gefahren", tour.type === "RIDDEN"),
				option(`komoot-type-${tour.id}`, "PLANNED", "Geplant", tour.type === "PLANNED")),
			choiceOf(`${tour.name}: Rad`, option(`komoot-bike-${tour.id}`, "ROAD", "Rennrad", true),
				option(`komoot-bike-${tour.id}`, "GRAVEL", "Gravel", false)));
		item.append(label, detail, switches);
		// what was already known cannot be changed by another import
		item.querySelectorAll("[type=radio]").forEach((input) => {
			input.disabled = Boolean(known && !known.deleted);
		});
		const valueOf = (kind) => item.querySelector(`[name="komoot-${kind}-${tour.id}"]:checked`).value;
		return { ...tour, item, chosen, showDetail, deleted: Boolean(known?.deleted), chosenType: () => valueOf("type"), chosenBike: () => valueOf("bike") };
	}

	/**
	 * Komoot only tells how long a ride took including the pauses. The speed needs the whole file, so it is only read for
	 * the rides that can be seen. That of a planned tour is an estimation of Komoot and does not help.
	 */
	const visible = new Set();
	let measuring = false;
	const observer = new IntersectionObserver((entries) => {
		entries.forEach(({ target, isIntersecting }) => (isIntersecting ? visible.add(target) : visible.delete(target)));
		measure();
	}, { root: page, rootMargin: "200px 0px" });

	async function measure() {
		if (measuring) {
			return;
		}
		measuring = true;
		while (visible.size > 0) {
			const [item] = visible;
			visible.delete(item);
			observer.unobserve(item);
			const tour = tours.find((other) => other.item === item);
			// an unreadable file is reported by the import
			const gpx = await tour?.file.text().catch(() => null);
			if (gpx) {
				tour.showDetail(averageSpeed(gpx));
			}
		}
		measuring = false;
	}

	async function showFolder() {
		const current = ++choices;
		showMessage("folder-problem");
		try {
			const [content, response] = await Promise.all([readKomootFolder(files), call(URL, { cache: "no-store" })]);
			if (!response.ok) {
				throw new Error("Das hat nicht geklappt. Versuche es gleich noch einmal.");
			}
			const known = new Map((await response.json()).map((tour) => [tour.id, tour]));
			if (current !== choices) {
				return;
			}
			if (content.tours.length === 0) {
				throw new Error("In diesem Ordner ist keine Tour, die mit komootgpx exportiert wurde.");
			}
			tours = content.tours.map((tour) => createItem(tour, known.get(tour.id)));
			list.replaceChildren(...tours.map(({ item }) => item));
			observer.disconnect();
			visible.clear();
			tours.filter(({ type }) => type === "RIDDEN").forEach(({ item }) => observer.observe(item));
			const ridden = tours.filter(({ type }) => type === "RIDDEN").length;
			find("found").textContent = `${ridden} gefahren, ${tours.length - ridden} geplant.${content.others > 0
				? ` ${count(content.others, "andere GPX-Datei wird", "andere GPX-Dateien werden")} übergangen.` : ""}`;
			["result", "decisions", "problem"].forEach((name) => showMessage(name));
			find("again").hidden = true;
			find("selection").hidden = false;
			find("foot").hidden = false;
			find("link").hidden = false;
			showCount();
			page.scrollTop = 0;
			onRead(true);
		} catch (error) {
			if (current === choices) {
				tours = [];
				find("link").hidden = true;
				showMessage("folder-problem", error.message);
				onRead(false);
			}
		}
	}

	/** Adds what has happened to the tour to the summary. */
	async function importTour(tour, force, summary, signal) {
		const result = await send(URL, { file: tour.file, type: tour.chosenType(), bike: tour.chosenBike(), force }, signal);
		summary[result.outcome].push(tour);
		if (!result.path) {
			return;
		}
		const known = new Set(result.pictures);
		for (const picture of tour.pictures) {
			const hash = known.size > 0 ? await hashOf(picture) : null;
			if (!known.has(hash)) {
				const { outcome } = await send(`${URL}/${tour.id}/pictures`, { file: picture }, signal);
				summary[outcome === "NEW" ? "pictures" : "badPictures"].push(picture);
			}
		}
	}

	function namesOf(items) {
		const names = document.createElement("ul");
		names.append(...items.map(({ name }) => {
			const item = document.createElement("li");
			item.textContent = name;
			return item;
		}));
		return names;
	}

	/** Tours that are only imported if the user wants that. */
	function decision(text, action, items) {
		const part = document.createElement("div");
		const button = document.createElement("button");
		button.type = "button";
		button.className = "button button--outline";
		button.textContent = action;
		button.addEventListener("click", () => run(items, true));
		part.append(text, namesOf(items), button);
		return part;
	}

	function showSummary(summary, stopped) {
		const parts = [
			summary.NEW.length > 0 && `${summary.NEW.length} neu`,
			summary.REPLACED.length > 0 && `${summary.REPLACED.length} aktualisiert`,
			summary.DUPLICATE.length + summary.KNOWN.length > 0 && `${summary.DUPLICATE.length + summary.KNOWN.length} schon vorhanden`,
			summary.pictures.length > 0 && count(summary.pictures.length, "neues Bild", "neue Bilder"),
		].filter(Boolean);
		showMessage("result", `${stopped ? "Bis dahin" : "Fertig"}: ${parts.length > 0 ? parts.join(", ") : "nichts Neues"}.`);
		const decisions = [
			summary.CHANGED.length > 0 && decision(summary.CHANGED.length === 1
				? "Diese Tour hat in Komoot inzwischen eine andere Strecke. In Wegelust ist noch die alte:"
				: "Diese Touren haben in Komoot inzwischen eine andere Strecke. In Wegelust ist noch die alte:",
				summary.CHANGED.length === 1 ? "Neue Strecke übernehmen" : "Neue Strecken übernehmen", summary.CHANGED),
			summary.DELETED.length > 0 && decision("In Wegelust gelöscht:", "Wieder importieren", summary.DELETED),
		].filter(Boolean);
		showMessage("decisions", ...decisions);
		const bad = [...summary.UNREADABLE, ...summary.badPictures];
		return bad.length > 0 ? ["Nicht lesbar:", namesOf(bad)] : [];
	}

	async function run(chosen, force) {
		if (running) {
			return;
		}
		running = new AbortController();
		// a folder that is still being read would replace what is imported
		choices++;
		const { signal } = running;
		const summary = Object.fromEntries(["NEW", "REPLACED", "DUPLICATE", "KNOWN", "CHANGED", "DELETED", "UNREADABLE", "pictures", "badPictures"]
			.map((name) => [name, []]));
		showMessage("problem");
		showMessage("result");
		showMessage("decisions");
		find("choice").disabled = true;
		find("selection").disabled = true;
		find("again").hidden = true;
		find("foot").hidden = false;
		start.hidden = true;
		find("progress").hidden = false;
		showCount();
		const bar = find("bar");
		bar.max = chosen.length;
		let problem = null;
		try {
			for (const [index, tour] of chosen.entries()) {
				bar.value = index;
				showState("Import läuft", `${index + 1} von ${chosen.length}`);
				find("progress-text").textContent = `${index + 1} von ${chosen.length}: ${tour.name}`;
				// it was selected although it had been deleted here
				await importTour(tour, force || tour.deleted, summary, signal);
			}
		} catch (error) {
			problem = error.name === "AbortError" ? null : error.message;
		}
		const stopped = problem !== null || signal.aborted;
		running = null;
		find("progress").hidden = true;
		find("choice").disabled = false;
		find("selection").disabled = false;
		start.hidden = false;
		// after an interruption the rest can be imported from here
		find("selection").hidden = !stopped;
		find("foot").hidden = !stopped;
		find("again").hidden = stopped;
		const unreadable = showSummary(summary, stopped);
		if (problem || unreadable.length > 0) {
			showMessage("problem", ...(problem ? [problem, " "] : []), ...unreadable);
		}
		showCount();
		const changed = summary.CHANGED.length;
		const imported = summary.NEW.length + summary.REPLACED.length;
		showState(stopped ? "Import unterbrochen" : "Import fertig",
			changed > 0 ? `${count(changed, "Tour hat", "Touren haben")} in Komoot eine neue Strecke`
				: imported > 0 ? `${count(imported, "Tour", "Touren")} importiert` : "Nichts Neues");
		page.scrollTop = 0;
		if (summary.NEW.length + summary.REPLACED.length + summary.DUPLICATE.length + summary.pictures.length > 0) {
			onImported();
		}
	}

	folder.addEventListener("change", () => {
		// cancelling the dialog keeps what is there
		if (folder.files.length > 0) {
			files = [...folder.files].map((file) => ({ file, path: file.webkitRelativePath || file.name }));
			showFolder();
		}
	});
	// what is there has changed
	find("again").addEventListener("click", showFolder);
	list.addEventListener("change", showCount);
	page.addEventListener("click", ({ target }) => {
		const { komootSelect, komootBike } = target.dataset;
		if (komootSelect) {
			tours.forEach(({ chosen }) => {
				chosen.checked = komootSelect === "all";
			});
			showCount();
		}
		if (komootBike) {
			list.querySelectorAll(`[type=radio][value="${komootBike}"]:not(:disabled)`).forEach((input) => {
				input.checked = true;
			});
		}
	});
	start.addEventListener("click", () => run(selected(), false));
	find("stop").addEventListener("click", () => running?.abort());
	window.addEventListener("beforeunload", (event) => {
		if (running) {
			event.preventDefault();
		}
	});

	return {
		hasTours: () => tours.length > 0,
		/** As if the user had chosen the folder. An import that is still running goes on instead. */
		open(dropped) {
			if (running) {
				onRead(true);
				return;
			}
			files = dropped;
			const transfer = new DataTransfer();
			files.forEach(({ file }) => transfer.items.add(file));
			folder.files = transfer.files;
			showFolder();
		},
	};
}
