/** Average speed in km/h, including climbs. */
const DEFAULTS = { ROAD: 25, GRAVEL: 18 };
const storageKey = (bike) => `radtour.speed.${bike}`;
export const rememberedSpeed = (bike) => Number(localStorage.getItem(storageKey(bike))) || DEFAULTS[bike];

/** The speed is remembered for each kind of bike. `onChange` is called when the user changes it. */
export function setupSpeed(bike, onChange) {
	const input = document.querySelector("#speed");

	function show() {
		input.value = rememberedSpeed(bike());
		onChange();
	}

	input.addEventListener("input", () => input.checkValidity() && onChange());
	input.addEventListener("change", () => {
		if (input.value !== "" && input.checkValidity()) {
			localStorage.setItem(storageKey(bike()), input.value);
		} else {
			// an empty field brings back the default
			if (input.value === "") {
				localStorage.removeItem(storageKey(bike()));
			}
			show();
		}
	});

	return { show, value: () => Number(input.value) };
}
