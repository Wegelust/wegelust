const DEFAULTS = { ROAD: "#road-speed", GRAVEL: "#gravel-speed", MTB: "#mtb-speed" };
/** From the form with the settings, which has the saved one as its default value. */
const usualSpeed = (bike) => Number(document.querySelector(DEFAULTS[bike]).defaultValue);

/**
 * The average speed of the planned route in km/h, including climbs. `onInput` is called whenever it is different.
 * `onChange` receives what the user has entered, or null for the usual speed of the bike.
 */
export function setupSpeed(bike, { onInput, onChange }) {
	const input = document.querySelector("#speed");
	let own = null;

	/** Null shows the usual speed. */
	function show(speed) {
		own = speed;
		input.value = own ?? usualSpeed(bike());
		onInput();
	}

	input.addEventListener("input", () => input.checkValidity() && onInput());
	input.addEventListener("change", () => {
		if (!input.checkValidity()) {
			show(own);
			return;
		}
		show(input.value === "" ? null : input.valueAsNumber);
		onChange(own);
	});

	return { show, value: () => Number(input.value) };
}
