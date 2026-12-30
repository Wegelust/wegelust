const GROW_MS = 280;
const SHRINK_MS = 220;

/** Moves the dialog between its own place and that of the small picture, where it is as small as that and invisible. */
function move(dialog, small, closing) {
	if (matchMedia("(prefers-reduced-motion: reduce)").matches) {
		return Promise.resolve();
	}
	dialog.getAnimations({ subtree: true }).forEach((animation) => animation.finish());
	const [from, to] = [small, dialog].map((element) => element.getBoundingClientRect());
	// without a position and with the pictures in the panel folded there is no place to go to
	const isVisible = from.width > 0;
	const x = isVisible ? from.x + from.width / 2 - to.x - to.width / 2 : 0;
	const y = isVisible ? from.y + from.height / 2 - to.y - to.height / 2 : 0;
	const timing = closing
		? { duration: SHRINK_MS, easing: "ease-in", direction: "reverse", fill: "both" }
		: { duration: GROW_MS, easing: "cubic-bezier(0.2, 0.8, 0.2, 1)" };
	const animations = [
		dialog.animate([
			{ translate: `${x}px ${y}px`, scale: isVisible ? from.width / to.width : 1, opacity: 0 },
			{ translate: "0 0", scale: 1, opacity: 1 },
		], timing),
		dialog.animate([{ opacity: 0 }, { opacity: 1 }], { ...timing, pseudoElement: "::backdrop" }),
	];
	return Promise.allSettled(animations.map(({ finished }) => finished));
}

/**
 * Shows the pictures of the selected tour on the map, and large when they are clicked there or in the panel. They are read
 * from the panel.
 */
export function createPictures(routeMap, panel) {
	let markers = [];
	let closing = false;

	const items = () => [...panel.querySelectorAll("[data-picture]")];
	const dialog = () => panel.querySelector("#picture");

	/** `small` is the picture that has been clicked, on the map or in the panel. */
	function open(item, small) {
		const { picture, title, time } = item.dataset;
		const element = dialog();
		const image = element.querySelector("img");
		// the small one is there at once, and the previous one must not be visible until the large one is loaded
		image.removeAttribute("src");
		image.style.backgroundImage = `url("${picture}/klein")`;
		image.src = picture;
		// the dialog has its size before the picture is loaded
		image.style.setProperty("--picture-width", `${item.dataset.width}px`);
		image.style.setProperty("--picture-ratio", item.dataset.width / item.dataset.height);
		image.alt = title ?? "Bild der Tour";
		element.querySelector("[data-picture-text]").textContent = [title, time].filter(Boolean).join(", ");
		element.dataset.shown = items().indexOf(item);
		element.querySelectorAll("[data-picture-step]").forEach((button) => {
			button.hidden = items().length < 2;
		});
		if (!element.open) {
			element.showModal();
			move(element, small, false);
		}
	}

	/** The picture goes back to its place on the map, or in the panel if that is unknown. */
	async function close() {
		if (closing) {
			return;
		}
		closing = true;
		const element = dialog();
		const item = items()[Number(element.dataset.shown)];
		await move(element, markerOf(item)?.querySelector("img") ?? item, true);
		element.close();
		// they keep it invisible until it is closed
		element.getAnimations({ subtree: true }).forEach((animation) => animation.cancel());
		closing = false;
	}

	/** After the last one comes the first one. */
	function step(by) {
		if (closing) {
			return;
		}
		const all = items();
		open(all[(Number(dialog().dataset.shown) + by + all.length) % all.length]);
	}

	/** Pictures can only be deleted while they are edited, so that it does not happen by accident. */
	function edit(editing) {
		const form = panel.querySelector("#pictures-form");
		form.reset();
		form.querySelectorAll(".pictures__choice").forEach((choice) => {
			choice.hidden = !editing;
		});
		// the choice is in front of them
		items().forEach((item) => {
			item.inert = editing;
		});
		form.querySelector("[data-pictures-delete]").hidden = !editing;
		panel.querySelector("[data-pictures-edit]").textContent = editing ? "Fertig" : "Bearbeiten";
		const add = panel.querySelector(".pictures__add");
		if (add) {
			add.hidden = editing;
		}
		showChosen();
	}

	function showChosen() {
		const form = panel.querySelector("#pictures-form");
		const number = form.querySelectorAll("[name=picture]:checked").length;
		const button = form.querySelector("[data-pictures-delete]");
		button.disabled = number === 0;
		button.textContent = number === 0 ? "Bilder löschen" : number === 1 ? "1 Bild löschen" : `${number} Bilder löschen`;
		form.dataset.confirm = number === 1 ? "Dieses Bild endgültig löschen?" : `Diese ${number} Bilder endgültig löschen?`;
	}

	const markerOf = (item) => markers.find((marker) => marker.item === item)?.marker.getElement();

	function emphasize(item, emphasized) {
		markerOf(item)?.classList.toggle("marker--highlighted", emphasized);
	}

	panel.addEventListener("click", ({ target }) => {
		const item = target.closest("[data-picture]");
		if (item) {
			open(item, item);
		} else if (target.closest("[data-pictures-edit]")) {
			edit(panel.querySelector("[data-pictures-delete]").hidden);
		} else if (target.closest("[data-picture-step]")) {
			step(Number(target.closest("[data-picture-step]").dataset.pictureStep));
		} else if (target.closest("[data-picture-close]") || target === dialog()) {
			close();
		}
	});
	panel.addEventListener("change", ({ target }) => {
		if (target.matches("#pictures-form [name=picture]")) {
			showChosen();
		}
	});
	// the Escape key, this event does not bubble
	panel.addEventListener("cancel", (event) => {
		if (event.target === dialog()) {
			event.preventDefault();
			close();
		}
	}, true);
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
					open(item, image);
				});
				return { item, marker: routeMap.addMarker(pin, [Number(item.dataset.lon), Number(item.dataset.lat)]) };
			}) : [];
		},
	};
}
