/** The same as in the styles, so that the popup grows and moves at once. */
const TIMING = { duration: 250, easing: "ease-out" };

/**
 * Lets a popup on the map move calmly when its `details` are opened or closed. It grows from the place it points to. If there is
 * no space for that, it moves to the other side of the place.
 */
export function animateDetails(details, popup, lngLat) {
	let movement = null;

	function toggle() {
		const element = popup.getElement();
		// without the tip, which may be at the top or at the bottom
		const box = element.querySelector(".maplibregl-popup-content");
		const from = box.getBoundingClientRect();
		movement?.cancel();
		// its side depends on the height it will have
		details.classList.add("is-measured");
		details.open = !details.open;
		popup.setLngLat(lngLat);
		details.open = !details.open;
		box.getBoundingClientRect();
		details.classList.remove("is-measured");
		details.open = !details.open;
		if (matchMedia("(prefers-reduced-motion: reduce)").matches) {
			return;
		}
		const to = box.getBoundingClientRect();
		// the edge next to the place stays there while the popup grows
		const edge = element.matches("[class*=anchor-bottom]") ? "bottom" : "top";
		const [x, y] = [from.left - to.left, from[edge] - to[edge]];
		if (Math.abs(x) < 1 && Math.abs(y) < 1) {
			return;
		}
		// the map itself uses the transform
		movement = element.animate([{ translate: `${x}px ${y}px` }, { translate: "0 0" }], TIMING);
		// it is on the other side at once
		element.querySelector(".maplibregl-popup-tip").animate([{ opacity: 0 }, { opacity: 0, offset: 0.5 }, { opacity: 1 }], TIMING);
	}

	details.querySelector("summary").addEventListener("click", (event) => {
		event.preventDefault();
		toggle();
	});
}
