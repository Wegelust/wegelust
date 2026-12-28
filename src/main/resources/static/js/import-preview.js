import { formatAscent, formatGradient, formatKilometers, formatMeters } from "./format.js";

/** How hard the steepest part is, or null if the elevation is unknown. */
export function describeClimb(climb) {
	if (!climb) {
		return null;
	}
	const length = climb.toMeters - climb.fromMeters;
	return climb.gradient < 0.01
		? "unter 1 %"
		: `${formatGradient(climb.gradient)} auf ${length < 1000 ? formatMeters(length) : formatKilometers(length)}`;
}

/** The figures of a file that is not imported yet, and a form to import it as a ride or a plan. */
export function setupImportPreview(form) {
	const find = (name) => form.querySelector(`[data-preview="${name}"]`);
	let file = null;

	return {
		show(newFile, bike, { name, type, distanceMeters, ascentMeters, steepest, slopes }) {
			file = newFile;
			form.elements.name.value = name.slice(0, 200);
			form.elements.bikes.value = bike;
			find("slopes").hidden = slopes.length === 0;
			find("climb-row").hidden = !steepest;
			find("climb").textContent = describeClimb(steepest) ?? "";
			find("distance").textContent = formatKilometers(distanceMeters);
			find("ascent").textContent = formatAscent(ascentMeters);
			// what the file seems to be comes first, and is also chosen by the enter key
			const buttons = [...form.querySelectorAll("[name=types]")];
			buttons.sort((a, b) => (b.value === type) - (a.value === type));
			buttons.forEach((button, index) => button.classList.toggle("button--outline", index > 0));
			find("actions").prepend(...buttons);
			form.hidden = false;
		},
		hide() {
			file = null;
			form.hidden = true;
		},
		/** `type` is "RIDDEN" or "PLANNED". */
		body(type) {
			const body = new FormData();
			body.append("files", file);
			body.append("types", type);
			body.append("bikes", form.elements.bikes.value);
			body.append("name", form.elements.name.value.trim());
			return body;
		},
	};
}
