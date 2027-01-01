import { call } from "./api.js";
import { formatAscent, formatKilometers, formatSpeed } from "./format.js";
import { choiceOf, option } from "./import-files.js";
import { readKomootFolder } from "./komoot-export.js";
import { panelMessage } from "./reachability.js";
import { averageSpeed, readTrack } from "./ride-speed.js";
import { createTrackMap } from "./track-map.js";

const URL = "/api/import/komoot";
/** Of the pictures with the shape of a track, in pixels. */
const SHAPE = { width: 62, height: 46, padding: 5 };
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

/** The track as the path of an SVG, without details that are smaller than a pixel. */
function shapeOf(line) {
	const { width, height, padding } = SHAPE;
	// degrees of longitude are shorter than those of latitude
	const scale = Math.cos(line[0][1] * Math.PI / 180);
	const points = line.map(([lon, lat]) => [lon * scale, -lat]);
	const range = (axis) => points.reduce(([min, max], point) => [Math.min(min, point[axis]), Math.max(max, point[axis])], [Infinity, -Infinity]);
	const [[left, right], [top, bottom]] = [range(0), range(1)];
	const zoom = Math.min((width - 2 * padding) / Math.max(right - left, 1e-6), (height - 2 * padding) / Math.max(bottom - top, 1e-6));
	const place = ([x, y]) => [width / 2 + (x - (left + right) / 2) * zoom, height / 2 + (y - (top + bottom) / 2) * zoom];
	let path = "";
	let last = null;
	points.map(place).forEach(([x, y], index) => {
		if (!last || index === points.length - 1 || Math.hypot(x - last[0], y - last[1]) >= 1) {
			path += `${last ? "L" : "M"}${x.toFixed(1)} ${y.toFixed(1)}`;
			last = [x, y];
		}
	});
	return path;
}

/** The tours in two groups. Those that have been deleted here are known as well. */
const GROUPS = [
	{ name: "new", title: "Neu", contains: ({ known }) => !known },
	{ name: "known", title: "Schon bekannt", contains: ({ known }) => known },
];

const count = (number, one, many) => (number === 1 ? `1 ${one}` : `${number} ${many}`);

/**
 * Imports a folder that komootgpx has exported. The browser reads it and sends one tour after the other, so nothing has to be
 * repeated after an interruption. The folder is chosen in `block`, its tours are shown in `page`. `mapPanel` shows one of
 * them on a map.
 *
 * `onRead` is told whether there are tours to show after a folder has been read. `onImported` is called when something new
 * has arrived.
 */
export function setupKomootImport(block, page, mapPanel, { onRead, onImported }) {
	const find = (name) => block.querySelector(`[data-komoot="${name}"]`) ?? page.querySelector(`[data-komoot="${name}"]`);
	const folder = find("folder");
	const start = find("start");
	/** What is in the folder, with paths. */
	let files = [];
	let tours = [];
	let running = null;
	/** Only created when it is needed. */
	let trackMap = null;
	/** The tour on the map. */
	let shown = null;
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
		// also visible while the group is closed
		GROUPS.forEach(({ name, contains }) => {
			find(`${name}-chosen`).textContent = `${selected().filter(contains).length} ausgewählt`;
		});
		if (!running && !find("selection").hidden) {
			showState("Touren auswählen", `${number} von ${tours.length} ausgewählt`);
		}
	}

	/** What is new comes first and is open. The others would only be in the way, unless there is nothing else. */
	function showGroups() {
		GROUPS.forEach(({ name, title, contains }) => {
			const group = tours.filter(contains);
			find(name).hidden = group.length === 0;
			find(name).open = name === "new" || group.length === tours.length;
			find(`${name}-title`).textContent = `${title} (${group.length})`;
			find(`${name}-list`).replaceChildren(...group.map(({ item }) => item));
		});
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
		chosen.checked = !known?.deleted && tour.bike !== null;
		label.append(chosen, ` ${tour.name}`);
		const detail = document.createElement("span");
		detail.className = "hint";
		const shape = document.createElement("button");
		shape.type = "button";
		shape.className = "import-files__shape";
		shape.setAttribute("aria-label", `${tour.name} auf der Karte zeigen`);
		shape.setAttribute("aria-expanded", "false");
		// until the file has been read
		shape.disabled = true;
		const showDetail = (speed) => {
			detail.textContent = [
				tour.distanceMeters !== null && formatKilometers(tour.distanceMeters),
				tour.ascentMeters !== null && formatAscent(tour.ascentMeters),
				tour.bike === null && "keine Radtour",
				speed && `Ø ${formatSpeed(speed)}`,
				tour.pictures.length > 0 && count(tour.pictures.length, "Bild", "Bilder"),
				known?.deleted && "in Wegelust gelöscht",
			].filter(Boolean).join(", ");
		};
		showDetail(null);
		const bike = tour.bike ?? "ROAD";
		const switches = document.createElement("div");
		switches.className = "import-files__choices";
		switches.append(
			choiceOf(`${tour.name}: Art`, option(`komoot-type-${tour.id}`, "RIDDEN", "Gefahren", tour.type === "RIDDEN"),
				option(`komoot-type-${tour.id}`, "PLANNED", "Geplant", tour.type === "PLANNED")),
			choiceOf(`${tour.name}: Rad`, option(`komoot-bike-${tour.id}`, "ROAD", "Rennrad", bike === "ROAD"),
				option(`komoot-bike-${tour.id}`, "GRAVEL", "Gravel", bike === "GRAVEL"),
				option(`komoot-bike-${tour.id}`, "MTB", "MTB", bike === "MTB"),
				option(`komoot-bike-${tour.id}`, "TOURING", "Tour", bike === "TOURING")));
		item.append(label, detail, shape, switches);
		const showShape = (line) => {
			shape.innerHTML = `<svg viewBox="0 0 ${SHAPE.width} ${SHAPE.height}" aria-hidden="true"><path/></svg>`;
			shape.querySelector("path").setAttribute("d", shapeOf(line));
			shape.disabled = false;
		};
		// what was already known cannot be changed by another import
		item.querySelectorAll("[type=radio]").forEach((input) => {
			input.disabled = Boolean(known && !known.deleted);
		});
		const valueOf = (kind) => item.querySelector(`[name="komoot-${kind}-${tour.id}"]:checked`).value;
		return { ...tour, item, chosen, detail, shape, showDetail, showShape, known: Boolean(known), deleted: Boolean(known?.deleted), chosenType: () => valueOf("type"), chosenBike: () => valueOf("bike") };
	}

	/**
	 * The shape needs the whole file, so it is only read for the tours that can be seen. The speed as well, because Komoot
	 * only tells how long a ride took including the pauses. That of a planned tour is an estimation and does not help.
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
			const track = gpx && readTrack(gpx);
			if (track?.line.length > 1) {
				tour.showShape(track.line);
				tour.showDetail(tour.type === "RIDDEN" ? averageSpeed(track) : null);
			}
		}
		measuring = false;
	}

	async function openMap(tour) {
		const gpx = await tour.file.text().catch(() => null);
		// something else may have been clicked in the meantime
		if (!gpx || !tours.includes(tour) || page.hidden) {
			return;
		}
		closeMap();
		shown = tour;
		tour.shape.setAttribute("aria-expanded", "true");
		mapPanel.querySelector("#komoot-map-title").textContent = tour.name;
		mapPanel.querySelector("[data-komoot-map=detail]").textContent = tour.detail.textContent;
		mapPanel.hidden = false;
		trackMap ??= createTrackMap(mapPanel.querySelector("[data-komoot-map=map]"));
		trackMap.show(readTrack(gpx).line);
	}

	function closeMap() {
		const hadFocus = mapPanel.contains(document.activeElement);
		mapPanel.hidden = true;
		shown?.shape.setAttribute("aria-expanded", "false");
		if (hadFocus) {
			shown?.shape.focus({ preventScroll: true });
		}
		shown = null;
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
			closeMap();
			tours = content.tours.map((tour) => createItem(tour, known.get(tour.id)));
			showGroups();
			observer.disconnect();
			visible.clear();
			tours.forEach(({ item }) => observer.observe(item));
			const ridden = tours.filter(({ type }) => type === "RIDDEN").length;
			find("found").textContent = `${ridden} gefahren, ${tours.length - ridden} geplant.${content.others > 0
				? ` ${count(content.others, "andere GPX-Datei wird", "andere GPX-Dateien werden")} übergangen.` : ""}`;
			const withoutBike = tours.filter(({ bike }) => bike === null).length;
			const withoutList = tours.every(({ bike }) => bike === undefined);
			find("no-bikes").hidden = !withoutList;
			find("bikes").textContent = withoutList
				? "Auch Wanderungen können dabei sein. Wähle ab, was du nicht brauchst."
				: `Das Rad kommt aus der Tourenliste von Komoot.${withoutBike > 0
					? ` ${count(withoutBike, "Tour ohne Rad ist", "Touren ohne Rad sind")} abgewählt.` : ""} Ändere, was nicht stimmt.`;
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
				showMessage("folder-problem", ...[panelMessage(error)].filter(Boolean));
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
			// Komoot may have the same ride twice, and the first one decides about the bike. Touring is often only its default.
			const ordered = chosen.toSorted((a, b) => (a.chosenBike() === "TOURING") - (b.chosenBike() === "TOURING"));
			for (const [index, tour] of ordered.entries()) {
				bar.value = index;
				showState("Import läuft", `${index + 1} von ${chosen.length}`);
				find("progress-text").textContent = `${index + 1} von ${chosen.length}: ${tour.name}`;
				// it was selected although it had been deleted here
				await importTour(tour, force || tour.deleted, summary, signal);
			}
		} catch (error) {
			problem = error.name === "AbortError" ? null : panelMessage(error);
		}
		const stopped = problem !== null || signal.aborted;
		running = null;
		find("progress").hidden = true;
		find("choice").disabled = false;
		find("selection").disabled = false;
		start.hidden = false;
		// after an interruption the rest can be imported from here
		find("selection").hidden = !stopped;
		if (!stopped) {
			closeMap();
		}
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
	find("selection").addEventListener("change", showCount);
	GROUPS.forEach(({ name }) => find(name).addEventListener("toggle", ({ target }) => {
		if (!target.open && target.contains(shown?.item ?? null)) {
			closeMap();
		}
	}));
	page.addEventListener("click", ({ target }) => {
		const { komootSelect } = target.dataset;
		const tour = tours.find(({ shape }) => shape.contains(target));
		if (tour && tour === shown) {
			closeMap();
		} else if (tour) {
			openMap(tour);
		}
		if (komootSelect) {
			tours.forEach(({ chosen }) => {
				chosen.checked = komootSelect === "all";
			});
			showCount();
		}
	});
	mapPanel.querySelector("[data-komoot-map=close]").addEventListener("click", closeMap);
	// before the page itself is closed
	document.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && !event.defaultPrevented && shown && !document.querySelector("dialog[open], :popover-open")) {
			event.preventDefault();
			closeMap();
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
		closeMap,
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
