import { readKomootTour } from "./komoot-export.js";

/** Only the points of a track count, planned routes may contain the time of their creation as well. */
function containsTimes(gpx) {
	const track = gpx.search(/<(?:\w+:)?trkpt\b/);
	return track !== -1 && /<(?:\w+:)?time>/.test(gpx.slice(track));
}

/** Planned tours of Komoot have times as well. */
function isRidden(gpx) {
	const komoot = readKomootTour(gpx);
	return komoot ? komoot.type === "RIDDEN" : containsTimes(gpx);
}

/** Devices write FIT files while riding. Garmin Connect puts them into a ZIP file. */
function isFromDevice(file) {
	return /\.(fit|zip)$/i.test(file.name);
}

/** The bike according to the type of the track, which not every device writes. Otherwise a road bike. */
export function bikeOf(gpx) {
	const type = gpx.match(/<(?:\w+:)?type>([^<]*)</)?.[1] ?? "";
	if (/gravel/i.test(type)) {
		return "GRAVEL";
	}
	return /mountain|mtb|downhill/i.test(type) ? "MTB" : "ROAD";
}

export function option(name, value, text, checked) {
	const label = document.createElement("label");
	label.className = "switch__option";
	const input = document.createElement("input");
	Object.assign(input, { type: "radio", name, value, checked });
	const caption = document.createElement("span");
	caption.textContent = text;
	label.append(input, caption);
	return label;
}

export function choiceOf(label, ...choices) {
	const options = document.createElement("div");
	options.className = "switch__options";
	options.setAttribute("role", "radiogroup");
	options.setAttribute("aria-label", label);
	options.append(...choices);
	return options;
}

/**
 * Suggests for each chosen file whether it is a ride or a plan and the bike, which the user can change.
 * `onSingle` receives the file if only one is chosen.
 */
export function setupImportFiles(form, onSingle) {
	const input = form.querySelector("[type=file]");
	const choice = document.querySelector("#import-files");
	const list = document.querySelector("#import-list");
	const button = form.querySelector("[type=submit]");
	/** Counts choices, to ignore files that have been replaced while they were read. */
	let choices = 0;

	async function showFiles() {
		const current = ++choices;
		const files = [...input.files];
		choice.hidden = true;
		list.replaceChildren();
		button.disabled = files.length > 0;
		// an unreadable file is reported by the import
		const contents = await Promise.all(files.map((file) => file.text().catch(() => "")));
		if (current !== choices) {
			return;
		}
		list.replaceChildren(...files.map((file, index) => {
			const item = document.createElement("li");
			item.className = "import-files__item";
			const name = document.createElement("span");
			name.className = "import-files__name";
			name.textContent = file.name;
			const ridden = isFromDevice(file) || isRidden(contents[index]);
			const bike = bikeOf(contents[index]);
			item.append(name,
				choiceOf(`${file.name}: Art`, option(`type-${index}`, "RIDDEN", "Gefahren", ridden),
					option(`type-${index}`, "PLANNED", "Geplant", !ridden)),
				choiceOf(`${file.name}: Rad`, option(`bike-${index}`, "ROAD", "Rennrad", bike === "ROAD"),
					option(`bike-${index}`, "GRAVEL", "Gravel", bike === "GRAVEL"),
					option(`bike-${index}`, "MTB", "MTB", bike === "MTB")));
			return item;
		}));
		choice.hidden = files.length === 0;
		button.disabled = false;
	}

	input.addEventListener("change", () => {
		if (input.files.length === 1) {
			onSingle(input.files[0]);
		} else {
			showFiles();
		}
	});
	form.addEventListener("reset", () => setTimeout(showFiles));
	// browsers may restore the chosen files when the page is reloaded
	showFiles();

	return {
		/** As if the user had chosen the files in the form. */
		choose(files) {
			const transfer = new DataTransfer();
			files.forEach((file) => transfer.items.add(file));
			input.files = transfer.files;
			showFiles();
		},
		body() {
			const body = new FormData();
			const files = [...input.files];
			files.forEach((file) => body.append("files", file));
			body.append("types", files.map((_, index) => form.elements[`type-${index}`].value).join(","));
			body.append("bikes", files.map((_, index) => form.elements[`bike-${index}`].value).join(","));
			return body;
		},
	};
}
