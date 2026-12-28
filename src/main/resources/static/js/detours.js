/**
 * The parts of the line that are not drawn yet, in either direction. They are added to `drawn`.
 * The way back is often the same as the way there, and the dashes of one would fill the gaps of the other.
 */
function undrawnParts(coordinates, drawn) {
	const parts = [];
	let part = null;
	// the elevation may differ between the directions
	const places = coordinates.map(([lon, lat]) => `${lon},${lat}`);
	for (let i = 1; i < coordinates.length; i++) {
		const [from, to] = [places[i - 1], places[i]];
		const section = from < to ? `${from} ${to}` : `${to} ${from}`;
		if (drawn.has(section)) {
			part = null;
			continue;
		}
		drawn.add(section);
		if (!part) {
			part = [coordinates[i - 1]];
			parts.push(part);
		}
		part.push(coordinates[i]);
	}
	return parts;
}

/**
 * Shows on the map how the route would run through each remembered place.
 * `calculate` receives the request for a route and returns it.
 */
export function createDetours(routeMap, calculate) {
	/** What should be visible: the id of each place, the request for the way through it, and a key for that. */
	let wanted = [];
	/** The coordinates of the calculated ways by their key. */
	const known = new Map();
	/** The keys of those without a way. */
	const failed = new Set();
	let highlighted = null;
	let running = false;

	function draw() {
		const drawn = new Set();
		const isHighlighted = ({ id }) => id === highlighted;
		// the highlighted one comes first, so that it is complete where others share the same road
		routeMap.setDetours(wanted.filter(({ key }) => known.has(key))
			.sort((a, b) => isHighlighted(b) - isHighlighted(a))
			.flatMap((place) => undrawnParts(known.get(place.key), drawn)
				.map((coordinates) => ({ coordinates, highlighted: isHighlighted(place) }))));
	}

	/** One after the other, so that the route itself does not have to wait for all of them. */
	async function run() {
		running = true;
		let next;
		while ((next = wanted.find(({ key }) => !known.has(key) && !failed.has(key)))) {
			const { key, request } = next;
			try {
				known.set(key, (await calculate(request)).coordinates);
				draw();
			} catch {
				// it is tried again after the next change
				failed.add(key);
			}
		}
		running = false;
	}

	return {
		/** Receives the id of each place and the request for the way through it. Only what has changed is calculated. */
		show(places) {
			wanted = places.map(({ id, request }) => ({ id, request, key: JSON.stringify(request) }));
			const keys = new Set(wanted.map(({ key }) => key));
			[...known.keys()].filter((key) => !keys.has(key)).forEach((key) => known.delete(key));
			failed.clear();
			draw();
			if (!running) {
				run();
			}
		},
		/** Emphasizes the way through one place, or none if the id is null. */
		highlight(id) {
			highlighted = id;
			draw();
		},
	};
}
