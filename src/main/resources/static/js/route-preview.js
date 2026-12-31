/**
 * Shows the way through a waypoint on the map while it is held.
 * `calculate` receives the stops and a signal to abort it, and returns the route between them.
 */
export function createRoutePreview(routeMap, calculate) {
	/** The stops to calculate next. Only the latest ones matter. */
	let wanted = null;
	/** Aborts what is being calculated, null if nothing is. */
	let running = null;
	/** Counts how often the preview has been removed, to ignore what arrives afterwards. */
	let removals = 0;

	/** One after the other, because BRouter finishes a leg even if the request was aborted. */
	async function run() {
		while (wanted) {
			const stops = wanted;
			const current = removals;
			wanted = null;
			running = new AbortController();
			try {
				const { coordinates } = await calculate(stops, running.signal);
				if (current === removals) {
					routeMap.setPreview(coordinates);
				}
			} catch {
				// There may be no way close to the pointer. The previous preview stays until there is one again.
			}
		}
		running = null;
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
			running?.abort();
		},
		remove() {
			wanted = null;
			running?.abort();
			removals++;
			routeMap.setPreview([]);
		},
	};
}
