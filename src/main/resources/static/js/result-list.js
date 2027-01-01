import { element } from "./dom.js";

/**
 * The results of a search, which are in the panel and on the map at the same time. Hovering one side emphasizes the other
 * one. Clicking either selects a result, the others step back. `draw` is called when the lines on the map have to look
 * different, `onSelect` when another result or none has been selected. `isOpen` tells whether there is a popover for the place
 * with this id, which already contains its name. `applyText` is the name of the button of each result, which stands
 * out for the selected one.
 */
export function createResultList(routeMap, list, { isActive, draw, onSelect, isOpen = () => false, applyText = "Zum Planen übernehmen" }) {
	const { map } = routeMap;
	const placeLabel = routeMap.createLabel();
	/** Indexes of the result below the pointer or with the focus, and of the chosen one. */
	let highlighted = null;
	let selected = null;

	const isEmphasized = (index) => index === highlighted || index === selected;

	function highlight(index) {
		if (index === highlighted) {
			return;
		}
		highlighted = index;
		[...list.children].forEach((item, i) => item.classList.toggle("is-highlighted", i === index));
		draw();
	}

	/** Scrolls along while the item unfolds, and the previous one folds up. */
	function keepVisible(item) {
		if (!item.matches(".is-selected")) {
			return;
		}
		item.scrollIntoView({ block: "nearest" });
		if (list.getAnimations({ subtree: true }).length > 0) {
			requestAnimationFrame(() => keepVisible(item));
		}
	}

	function select(index) {
		selected = index;
		[...list.children].forEach((item, i) => {
			item.classList.toggle("is-selected", i === index);
			item.querySelector(".suggestions__choose").setAttribute("aria-pressed", i === index);
			item.querySelector(".suggestions__apply").classList.toggle("button--outline", i !== index);
		});
		if (list.children[index]) {
			keepVisible(list.children[index]);
		}
		draw();
		onSelect();
	}

	/** Tells the name of a place below the pointer, if there is one. Null as index ends hovering. */
	function hover(index, place = null) {
		if (place && !isOpen(place.id)) {
			placeLabel.setLngLat(place.lngLat).setText(place.title).addTo(map);
		} else {
			placeLabel.remove();
		}
		map.getCanvas().style.cursor = index === null ? "" : "pointer";
		highlight(index);
	}

	/** The places belong to their result. */
	const at = (point, place = routeMap.supplyAt(point)) => place?.index ?? routeMap.suggestionAt(point);

	function createItem({ color, title, preview = [], details, more = [], onApply }, index) {
		const item = element("li", "suggestions__item");
		item.style.setProperty("--suggestion-color", color);
		const choose = element("button", "suggestions__choose");
		choose.type = "button";
		const detailList = element("span", "suggestions__details");
		detailList.append(...details.map(([text, deviates]) =>
			element("span", `suggestions__detail${deviates ? " suggestions__detail--deviates" : ""}`, text)));
		choose.append(...title, detailList, ...preview);
		choose.setAttribute("aria-pressed", false);
		choose.addEventListener("click", () => select(index === selected ? null : index));
		const apply = element("button", "button button--outline suggestions__apply", applyText);
		apply.type = "button";
		apply.addEventListener("click", onApply);
		for (const event of ["mouseenter", "focusin"]) {
			item.addEventListener(event, () => highlight(index));
		}
		for (const event of ["mouseleave", "focusout"]) {
			item.addEventListener(event, () => highlight(null));
		}
		item.append(choose);
		if (more.length > 0) {
			const unfolded = element("div", "suggestions__more");
			unfolded.append(...more);
			item.append(unfolded);
		}
		item.append(apply);
		return item;
	}

	map.on("mousemove", ({ point, originalEvent }) => {
		if (isActive() && list.children.length > 0 && !originalEvent.buttons && !map.isMoving()) {
			const place = routeMap.supplyAt(point);
			hover(at(point, place), place);
		}
	});
	for (const event of ["mouseout", "movestart"]) {
		map.on(event, () => isActive() && hover(null));
	}

	return {
		/**
		 * Each result has a `color`, the elements of its `title`, `details` as text and whether it deviates, and `onApply`.
		 * It may have elements as `preview` below the details, and `more` that unfolds while it is selected.
		 */
		show: (results) => list.replaceChildren(...results.map(createItem)),
		clear() {
			list.replaceChildren();
			hover(null);
			select(null);
		},
		select,
		endHover: () => hover(null),
		hideLabel: () => placeLabel.remove(),
		at,
		selected: () => selected,
		/** The one whose details are on the map. */
		current: () => highlighted ?? selected,
		isEmphasized,
		isDimmed: (index) => selected !== null && !isEmphasized(index),
		/** The best one is on top of the others, but below the selected and the highlighted one. */
		order(index) {
			if (index === highlighted) {
				return 2;
			}
			return index === selected ? 1 : -index;
		},
	};
}
