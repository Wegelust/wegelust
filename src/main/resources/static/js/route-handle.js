import { nearestPlace } from "./route-hover.js";

/** The handle is at most this far above the pointer, in pixels. Otherwise the cursor would hide the place. */
const ABOVE_POINTER = 12;
/** How far from the route the place above the pointer may be, in pixels. The area of the handle that can be pressed depends on both. */
const REACH = 8;
/** The handle appears this close to the pointer when it comes from above, in pixels. */
const ON_ROUTE = 4;
/** How far the handle moves up for every pixel the pointer moves. Less than 1, otherwise it would stand still or move up while the pointer moves down. */
const RISE = 0.5;

/**
 * Shows a handle on the route at the pointer or slightly above it. It becomes a waypoint when it is pressed, and can be dragged anywhere.
 * `editableRoute` returns the route, or null if it cannot be changed at the moment.
 * `onInsert` receives the position of the new waypoint, and how far from the start the handle has been on the route.
 * `onClick` is called when the handle is pressed without being moved, and returns whether that already had another effect. Then nothing is inserted.
 * `onMenu` receives the place on the route after a click with the right button.
 * `onHover` receives how far from the start the handle is on the route, or null when it disappears.
 * `onDrag` receives the same whenever the handle is dragged somewhere else, and `onCancel` is called if it will not be inserted after all.
 */
export function createRouteHandle(routeMap, editableRoute, { onInsert, onClick, onMenu, onHover, onDrag, onCancel }) {
	const { map } = routeMap;
	let marker = null;
	let distanceFromStart = 0;
	let held = false;
	/** Where the pointer has been before, and how far the handle is above it. */
	let pointer = null;
	let offset = 0;

	function hide() {
		held = false;
		if (marker) {
			marker.remove();
			marker = null;
			onHover(null);
		}
	}

	function insert() {
		const position = marker.getLngLat().wrap();
		hide();
		onInsert(position, distanceFromStart);
	}

	function show(lngLat) {
		if (marker) {
			marker.setLngLat(lngLat);
			return;
		}
		const pin = document.createElement("div");
		pin.className = "marker marker--handle";
		pin.title = "Ziehen, um einen Wegpunkt einzufügen";
		pin.addEventListener("pointerdown", (event) => {
			if (event.button === 0 && event.isPrimary) {
				held = true;
				pin.classList.add("is-held");
			}
		});
		// the map does not notice it, because the handle can be dragged
		pin.addEventListener("contextmenu", (event) => {
			event.preventDefault();
			event.stopPropagation();
			const place = marker.getLngLat().wrap();
			hide();
			onMenu(place);
		});
		// without having been moved
		pin.addEventListener("click", (event) => {
			event.stopPropagation();
			held = false;
			pin.classList.remove("is-held");
			if (!onClick()) {
				insert();
			}
		});
		marker = routeMap.addMarker(pin, lngLat, { draggable: true });
		marker.on("move", () => onDrag(marker.getLngLat().wrap(), distanceFromStart));
		marker.on("dragend", insert);
	}

	/** Waypoints and places on the route can be clicked themselves, and controls may hide the place above the pointer. */
	const isCovered = ({ clientX, clientY }) => [clientY, clientY - ABOVE_POINTER].some((y) => {
		const elements = document.elementsFromPoint(clientX, y);
		return !map.getCanvasContainer().contains(elements[0] ?? null) || elements.some((element) =>
			element !== marker?.getElement() && element.matches(".marker, .maplibregl-popup"));
	});

	const nearestAbove = (route, { x, y }, offset, maxDistance = REACH) =>
		nearestPlace(map, route, { x, y: y - offset }, maxDistance, marker ? distanceFromStart : 0);

	/** Coming from below the handle is above the pointer at once. From the other sides it starts level with the pointer. */
	function firstPlace(route, point) {
		const above = nearestAbove(route, point, ABOVE_POINTER);
		const level = nearestAbove(route, point, 0, above ? ABOVE_POINTER + REACH : ON_ROUTE);
		// a steep line is about as far from the pointer as from the place above it
		const fromBelow = above && (!level || level.distance - above.distance > ABOVE_POINTER / 2);
		offset = fromBelow ? ABOVE_POINTER : 0;
		if (fromBelow) {
			return above;
		}
		return level?.distance < REACH ? level : null;
	}

	/** The handle moves up with the pointer, as far as the route is still within reach there. */
	function nextPlace(route, point) {
		offset = Math.min(offset + RISE * Math.hypot(point.x - pointer.x, point.y - pointer.y), ABOVE_POINTER);
		let place = nearestAbove(route, point, offset);
		while (!place && offset > 0) {
			offset = Math.max(offset - 2, 0);
			place = nearestAbove(route, point, offset);
		}
		return place;
	}

	map.on("mousemove", ({ point, originalEvent }) => {
		if (originalEvent.buttons) {
			return;
		}
		if (held) {
			// the browser has cancelled it
			hide();
			onCancel();
		}
		const route = editableRoute();
		const place = route && !map.isMoving() && !isCovered(originalEvent) ? (marker ? nextPlace : firstPlace)(route, point) : null;
		pointer = point;
		if (place) {
			distanceFromStart = place.distanceFromStart;
			show(place.lngLat);
			onHover(distanceFromStart);
		} else {
			hide();
		}
	});
	const hideUnlessHeld = () => held || hide();
	map.on("movestart", hideUnlessHeld);
	map.getCanvasContainer().addEventListener("mouseleave", hideUnlessHeld);

	return { hide, isVisible: () => marker !== null };
}
