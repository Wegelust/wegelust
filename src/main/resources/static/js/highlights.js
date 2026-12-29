import {
	addHighlightPicture, createHighlight, decideHighlight, deleteHighlight, deleteHighlightPicture, editHighlight, loadHighlights,
} from "./api.js";
import { formatKilometers, formatMeters } from "./format.js";
import { distance } from "./line.js";
import { nameOf } from "./pois.js";

const OSM_ID = /^(node|way|relation)\/\d+$/;

function button(text, onClick, style = "button--outline") {
	const result = document.createElement("button");
	result.type = "button";
	result.className = `button ${style}`;
	result.textContent = text;
	result.addEventListener("click", onClick);
	return result;
}

const formatDistance = (meters) => (meters < 1000 ? formatMeters(meters) : formatKilometers(meters));

/**
 * The highlights of the user: their page, where they are created and kept up to date, and their layer on the map.
 * `show` receives those that are visible on the map, with the list for their items. `onChange` receives all of them after each change.
 */
export function createHighlights(routeMap, { show, select, onChange }) {
	const find = (selector) => document.querySelector(selector);
	const panel = find("#highlights");
	const toggle = find("#highlights-toggle");
	const search = find("#highlight-search");
	const errorMessage = find("#highlights-error");
	const picking = find("#highlight-picking");
	const dialog = find("#highlight-dialog");
	const form = find("#highlight-form");
	const formError = find("#highlight-form-error");

	/** Null until they have been loaded. */
	let all = null;
	/** Whether the page is open. */
	let open = false;
	/** Receives the next position that is clicked on the map. */
	let onPick = null;
	/** Stores what has been entered in the dialog. */
	let onSubmit = null;
	/** Counts requests, to ignore an older answer that arrives late. */
	let loads = 0;

	const active = () => (all ?? []).filter(({ archived }) => !archived);

	function showError(message) {
		errorMessage.textContent = message;
		errorMessage.hidden = !message;
	}

	/** What the map and the page show. */
	function render() {
		const text = open ? search.value.trim().toLocaleLowerCase("de") : "";
		const matching = active().filter(({ name }) => name.toLocaleLowerCase("de").includes(text));
		show(open || toggle.checked ? matching : [], find("#highlight-list"));
		if (!open || !all) {
			return;
		}
		const problems = active().filter(({ problem }) => problem);
		const archived = all.filter((highlight) => highlight.archived);
		find("#highlight-problems").hidden = problems.length === 0;
		find("#highlight-problems-title").textContent = `Bitte prüfen (${problems.length})`;
		find("#highlight-problem-list").replaceChildren(...problems.map(createProblem));
		find("#highlight-list-title").textContent = `Highlights (${active().length})`;
		find("#highlight-empty").hidden = active().length > 0;
		search.hidden = active().length <= 5 && !text;
		find("#highlight-search-empty").hidden = !text || matching.length > 0;
		find("#highlight-archive").hidden = archived.length === 0;
		find("#highlight-archive-title").textContent = `Gibt es nicht mehr (${archived.length})`;
		find("#highlight-archive-list").replaceChildren(...archived.map((highlight) => {
			const item = document.createElement("li");
			item.className = "highlight-check";
			const name = document.createElement("strong");
			name.textContent = highlight.name;
			const actions = document.createElement("div");
			actions.className = "highlight-check__actions";
			actions.append(button("Gibt es doch noch", () => decide(highlight, { decision: "RESTORE" })),
				button("Löschen", () => remove(highlight), "button--quiet button--danger"));
			item.append(name, actions);
			return item;
		}));
	}

	async function load() {
		const current = ++loads;
		try {
			const loaded = await loadHighlights();
			if (current === loads) {
				all = loaded;
				showError("");
				render();
				onChange(all);
			}
		} catch (error) {
			if (current === loads) {
				showError(error.message);
			}
		}
	}

	/** Changes something and shows the result. */
	async function change(request) {
		showError("");
		try {
			await request();
		} catch (error) {
			showError(error.message);
		}
		// also after an error, because something else may have changed it
		await load();
	}

	const decide = (highlight, decision) => change(() => decideHighlight(highlight.key, decision));

	function remove(highlight) {
		const { tours, name } = highlight;
		const text = tours === 0 ? "" : tours === 1 ? " Eine geplante Tour enthält es." : ` ${tours} geplante Touren enthalten es.`;
		if (confirm(`„${name}“ endgültig löschen?${text} Gefahrene Touren behalten es.`)) {
			change(() => deleteHighlight(highlight.key));
		}
	}

	function describe({ problem, name, newName, lon, lat, replacements }) {
		switch (problem) {
			case "MISSING": return "OpenStreetMap kennt diesen POI nicht mehr. Er kann geschlossen oder nur neu eingezeichnet sein.";
			case "CLOSED": return "Laut OpenStreetMap ist dieser POI geschlossen.";
			case "MOVED": return replacements.length === 0 ? "Der POI liegt bei OpenStreetMap jetzt woanders."
				: `Der POI liegt bei OpenStreetMap jetzt ${formatDistance(distance([lon, lat], [replacements[0].lon, replacements[0].lat]))} entfernt.`;
			default: return newName && newName !== name ? `Der POI heißt bei OpenStreetMap jetzt „${newName}“.` : "Der POI hat bei OpenStreetMap einen anderen Namen.";
		}
	}

	/** Asks what is right. OpenStreetMap does not tell why something has changed, its history may help. */
	function createProblem(highlight) {
		const { problem, name, newName, poiId, lon, lat, replacements } = highlight;
		const item = document.createElement("li");
		item.className = "highlight-check";
		const title = button(name, () => select(highlight), "button--quiet highlight-check__name");
		const text = document.createElement("p");
		text.textContent = `${describe(highlight)} `;
		if (OSM_ID.test(poiId)) {
			const link = document.createElement("a");
			link.href = `https://www.openstreetmap.org/${poiId}/history`;
			link.target = "_blank";
			link.rel = "noopener noreferrer";
			link.textContent = "Verlauf ansehen";
			text.append(link);
		}
		const actions = document.createElement("div");
		actions.className = "highlight-check__actions";
		actions.append(button("Bleibt", () => decide(highlight, { decision: "KEEP" })));
		if (problem === "RENAMED" && newName && newName !== name) {
			actions.append(button("Namen übernehmen", () => decide(highlight, { decision: "RENAMED" })));
		}
		if (problem === "MOVED" && replacements.length > 0) {
			actions.append(button("Umgezogen", () => decide(highlight, { decision: "MOVED", poiId: replacements[0].poiId })));
		}
		if (problem === "MISSING" || problem === "CLOSED") {
			replacements.forEach((place) => {
				const meters = formatDistance(distance([lon, lat], [place.lon, place.lat]));
				actions.append(button(`Jetzt „${place.name ?? "ohne Namen"}“, ${meters} entfernt`,
					() => decide(highlight, { decision: "MOVED", poiId: place.poiId })));
			});
			actions.append(button("Umgezogen …", () => move(highlight)));
		}
		if (problem !== "RENAMED") {
			actions.append(button("Gibt es nicht mehr", () => decide(highlight, { decision: "GONE" })));
		}
		item.append(title, text, actions);
		return item;
	}

	/** The next click on the map tells the position. */
	function pick(text, receive) {
		onPick = receive;
		find("#highlight-picking-text").textContent = text;
		picking.hidden = !receive;
		find("#highlight-create").disabled = Boolean(receive);
		routeMap.map.getCanvas().style.cursor = receive ? "crosshair" : "";
		if (receive) {
			picking.scrollIntoView({ block: "nearest" });
		}
	}

	const stopPicking = () => pick("", null);

	function move(highlight) {
		pick(`Klicke auf die Karte, wo „${highlight.name}“ jetzt ist.`, ({ lng, lat }) =>
			decide(highlight, { decision: "MOVED", lon: lng, lat }));
	}

	function openDialog(title, { name = "", description = "", pictures = [] }, submit) {
		find("#highlight-dialog-title").textContent = title;
		form.elements.name.value = name;
		form.elements.description.value = description ?? "";
		// not for the shared account
		if (form.elements.files) {
			form.elements.files.value = "";
		}
		find("#highlight-pictures").hidden = pictures.length === 0;
		find("#highlight-pictures-list").replaceChildren(...pictures.map((id) => {
			const label = document.createElement("label");
			label.className = "check";
			const box = document.createElement("input");
			box.type = "checkbox";
			box.name = "removed";
			box.value = id;
			const image = document.createElement("img");
			image.src = `/bilder/${id}/klein`;
			image.alt = "Bild";
			label.append(box, image);
			return label;
		}));
		formError.hidden = true;
		onSubmit = submit;
		dialog.showModal();
	}

	/** After the highlight itself has been stored. One that fails does not prevent the others. */
	async function changePictures(key) {
		const failed = [];
		for (const picture of new FormData(form).getAll("removed")) {
			await deleteHighlightPicture(key, picture);
		}
		for (const file of form.elements.files?.files ?? []) {
			await addHighlightPicture(key, file).catch((error) => failed.push(`${file.name}: ${error.message}`));
		}
		return failed.join(" ");
	}

	/** At a free position, or for a place that has been found. */
	function create({ lon, lat, name, id = null, type = null }) {
		openDialog("Highlight erstellen", { name }, async (texts) => {
			const created = await createHighlight({ ...texts, lon, lat, poiId: id, poiType: type });
			if (!open && !toggle.checked) {
				// otherwise it would not be visible
				toggle.checked = true;
				toggle.dispatchEvent(new Event("change", { bubbles: true }));
			}
			const problem = await changePictures(created.id.split("/")[1]);
			await load();
			showError(problem);
			const highlight = all?.find((other) => other.id === created.id);
			if (highlight) {
				select(highlight);
			}
		});
	}

	form.addEventListener("submit", async (event) => {
		event.preventDefault();
		const submit = form.querySelector("[type=submit]");
		submit.disabled = true;
		formError.hidden = true;
		try {
			await onSubmit({ name: form.elements.name.value.trim(), description: form.elements.description.value.trim() });
			dialog.close();
		} catch (error) {
			formError.textContent = error.message;
			formError.hidden = false;
		} finally {
			submit.disabled = false;
		}
	});
	find("#highlight-dialog-cancel").addEventListener("click", () => dialog.close());
	find("#highlight-create").addEventListener("click", () =>
		pick("Klicke auf die Karte, wo das Highlight ist.", ({ lng, lat }) => create({ lon: lng, lat })));
	find("#highlight-picking-stop").addEventListener("click", stopPicking);
	search.addEventListener("input", render);
	toggle.addEventListener("change", () => (toggle.checked && !all ? load() : render()));
	document.addEventListener("keydown", (event) => {
		if (event.key === "Escape" && onPick && !event.defaultPrevented) {
			event.preventDefault();
			stopPicking();
		}
	}, true);
	if (toggle.checked) {
		load();
	}

	return {
		create,
		/** Has to be called when another view is shown. */
		setOpen(opened) {
			if (open && !opened) {
				stopPicking();
				search.value = "";
			}
			open = opened;
			if (open || (toggle.checked && all)) {
				// a deleted tour may have taken some with it, or an import may have brought new ones
				load();
			}
			render();
		},
		/** Returns whether the click was meant for a highlight. */
		clickMap({ lngLat }) {
			if (!onPick) {
				return false;
			}
			const receive = onPick;
			stopPicking();
			receive(lngLat.wrap());
			return true;
		},
		/** What can be done with a place or highlight in its popup. */
		actionsFor(poi) {
			if (poi.type !== "HIGHLIGHT") {
				const known = active().some(({ poiId }) => poiId === poi.id);
				return known ? [] : [button("Als Highlight speichern", () => create({ ...poi, name: nameOf(poi) }), "button--quiet")];
			}
			const own = open && all?.find(({ id }) => id === poi.id);
			return own ? [
				button("Bearbeiten", () => openDialog("Highlight bearbeiten", own, async (texts) => {
					await editHighlight(own.key, texts);
					const problem = await changePictures(own.key);
					await load();
					showError(problem);
				})),
				button("Verschieben", () => move(own)),
				button("Gibt es nicht mehr", () => decide(own, { decision: "GONE" }), "button--quiet"),
				button("Löschen", () => remove(own), "button--quiet button--danger"),
			] : [];
		},
	};
}
