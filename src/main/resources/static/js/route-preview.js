/**
 * Shows the way through a waypoint on the map while it is held.
 * `calculate` receives the stops and returns the route between them.
 */
export function createRoutePreview(routeMap, calculate) {
	/** The stops to calculate next. Only the latest ones matter. */
	let wanted = null;
	let running = false;
	/** Counts how often the preview has been removed, to ignore what arrives afterwards. */
	let removals = 0;

	/** One after the other, because the server would finish calculating even if the request was aborted. */
	async function run() {
		running = true;
		while (wanted) {
			const stops = wanted;
			const current = removals;
			wanted = null;
			try {
				const { coordinates } = await calculate(stops);
				if (current === removals) {
					routeMap.setPreview(coordinates);
				}
			} catch {
				// There may be no way close to the pointer. The previous preview stays until there is one again.
			}
		}
		running = false;
	}

	return {
		show(stops) {
			wanted = stops;
			if (!running) {
				run();
			}
		},
		/** Calculates nothing more, but what is visible stays. */
		finish() {
			wanted = null;
		},
		remove() {
			wanted = null;
			removals++;
			routeMap.setPreview([]);
		},
	};
}
