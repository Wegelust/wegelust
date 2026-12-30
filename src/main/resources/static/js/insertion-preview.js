/**
 * Shows which waypoints a new one would be connected to by a click on the map, with straight lines to the pointer.
 * `stopsAt` receives a position and returns the new waypoint with those before and after it, or null if a click there
 * would not add one.
 */
export function createInsertionPreview(routeMap, stopsAt) {
	const { map } = routeMap;
	let visible = false;
	/** Where the pointer has been last. */
	let pointer = null;
	/** The next frame, because the pointer may move several times until then. */
	let frame = null;

	function hide() {
		cancelAnimationFrame(frame);
		frame = null;
		if (visible) {
			visible = false;
			routeMap.setInsertion([]);
		}
	}

	function update(position) {
		const stops = stopsAt(position);
		if (!stops) {
			hide();
			return;
		}
		visible = true;
		routeMap.setInsertion(stops.map(({ lon, lat }) => [lon, lat]));
	}

	map.on("mousemove", ({ lngLat, originalEvent }) => {
		// markers, popups and the handle on the route can be clicked themselves
		if (originalEvent.buttons || map.isMoving() || originalEvent.target !== map.getCanvas()) {
			hide();
			return;
		}
		cancelAnimationFrame(frame);
		pointer = lngLat.wrap();
		frame = requestAnimationFrame(() => update(pointer));
	});
	map.on("movestart", hide);
	map.getCanvasContainer().addEventListener("mouseleave", hide);

	return {
		hide,
		/** Has to be called when a click has another effect than before. */
		refresh() {
			if (visible) {
				update(pointer);
			}
		},
	};
}
