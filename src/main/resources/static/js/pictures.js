/**
 * Shows the pictures of the selected tour on the map, and large when they are clicked there or in the panel. They are read
 * from the panel.
 */
export function createPictures(routeMap, panel) {
	let markers = [];

	const items = () => [...panel.querySelectorAll("[data-picture]")];
	const dialog = () => panel.querySelector("#picture");

	function open(item) {
		const { picture, title, time } = item.dataset;
		const element = dialog();
		const image = element.querySelector("img");
		image.src = picture;
		image.width = item.dataset.width;
		image.height = item.dataset.height;
		image.alt = title ?? "Bild der Tour";
		element.querySelector("[data-picture-text]").textContent = [title, time].filter(Boolean).join(", ");
		element.querySelector("[data-picture-delete]").action = `${picture}/delete`;
		element.dataset.shown = items().indexOf(item);
		element.querySelectorAll("[data-picture-step]").forEach((button) => {
			button.hidden = items().length < 2;
		});
		if (!element.open) {
			element.showModal();
		}
	}

	/** After the last one comes the first one. */
	function step(by) {
		const all = items();
		open(all[(Number(dialog().dataset.shown) + by + all.length) % all.length]);
	}

	function emphasize(item, emphasized) {
		markers.find((marker) => marker.item === item)?.marker.getElement().classList.toggle("marker--highlighted", emphasized);
	}

	panel.addEventListener("click", ({ target }) => {
		const item = target.closest("[data-picture]");
		if (item) {
			open(item);
		} else if (target.closest("[data-picture-step]")) {
			step(Number(target.closest("[data-picture-step]").dataset.pictureStep));
		} else if (target.closest("[data-picture-close]") || target === dialog()) {
			dialog().close();
		}
	});
	panel.addEventListener("keydown", (event) => {
		if (dialog()?.open && ["ArrowLeft", "ArrowRight"].includes(event.key) && items().length > 1) {
			event.preventDefault();
			step(event.key === "ArrowLeft" ? -1 : 1);
		}
	});
	for (const [event, emphasized] of [["mouseover", true], ["focusin", true], ["mouseout", false], ["focusout", false]]) {
		panel.addEventListener(event, ({ target }) => {
			const item = target.closest("[data-picture]");
			if (item) {
				emphasize(item, emphasized);
			}
		});
	}

	return {
		/** Has to be called after the panel has changed. */
		show(visible) {
			markers.forEach(({ marker }) => marker.remove());
			markers = visible ? items().filter(({ dataset }) => dataset.lon).map((item) => {
				const pin = document.createElement("button");
				pin.type = "button";
				pin.className = "marker marker--picture";
				pin.setAttribute("aria-label", item.dataset.title ? `Bild: ${item.dataset.title}` : "Bild");
				const image = document.createElement("img");
				image.src = `${item.dataset.picture}/klein`;
				image.alt = "";
				pin.append(image);
				// the click must not end the selection of a place as well
				pin.addEventListener("click", (event) => {
					event.stopPropagation();
					open(item);
				});
				return { item, marker: routeMap.addMarker(pin, [Number(item.dataset.lon), Number(item.dataset.lat)]) };
			}) : [];
		},
	};
}
