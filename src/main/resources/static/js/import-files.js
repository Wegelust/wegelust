/** Only the points of a track count, planned routes may contain the time of their creation as well. */
function containsTimes(gpx) {
	const track = gpx.search(/<(?:\w+:)?trkpt\b/);
	return track !== -1 && /<(?:\w+:)?time>/.test(gpx.slice(track));
}

function option(index, value, text, checked) {
	const label = document.createElement("label");
	label.className = "switch__option";
	const input = document.createElement("input");
	Object.assign(input, { type: "radio", name: `type-${index}`, value, checked });
	const name = document.createElement("span");
	name.textContent = text;
	label.append(input, name);
	return label;
}

/**
 * Suggests for each chosen file whether it is a ride or a plan, which the user can change.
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
		const ridden = await Promise.all(files.map((file) => file.text().then(containsTimes, () => false)));
		if (current !== choices) {
			return;
		}
		list.replaceChildren(...files.map((file, index) => {
			const item = document.createElement("li");
			item.className = "import-files__item";
			const name = document.createElement("span");
			name.className = "import-files__name";
			name.textContent = file.name;
			const options = document.createElement("div");
			options.className = "switch__options";
			options.setAttribute("role", "radiogroup");
			options.setAttribute("aria-label", file.name);
			options.append(option(index, "RIDDEN", "Gefahren", ridden[index]), option(index, "PLANNED", "Geplant", !ridden[index]));
			item.append(name, options);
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
			return body;
		},
	};
}
