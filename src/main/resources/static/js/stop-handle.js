const STEPS = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1, PageDown: -5, PageUp: 5 };

/**
 * Lets a stop be moved along its line, with the pointer or the arrow keys. `length` returns the length of the line in
 * kilometers, and `position` where the stop is. `onMove` receives its new kilometer, which may be beyond the ends. `onStep` is
 * called after a key has moved it, and `onDrop` when it has been dragged. A click that does not drag it is left alone.
 */
export function makeMovable(handle, line, { length, position, onMove, onStep, onDrop }) {
	handle.addEventListener("pointerdown", (event) => {
		if (event.button !== 0) {
			return;
		}
		const startX = event.clientX;
		const startKm = position();
		const { width } = line.getBoundingClientRect();
		let dragged = false;
		handle.setPointerCapture(event.pointerId);
		const listeners = new AbortController();
		const { signal } = listeners;
		handle.addEventListener("pointermove", (moved) => {
			// a click may move the pointer a little
			dragged ||= Math.abs(moved.clientX - startX) > 3;
			if (dragged) {
				onMove(startKm + ((moved.clientX - startX) / width) * length());
			}
		}, { signal });
		for (const end of ["pointerup", "pointercancel"]) {
			handle.addEventListener(end, () => {
				listeners.abort();
				if (dragged) {
					onDrop();
				}
			}, { signal });
		}
		// otherwise the click after dragging would select the stop or end that
		handle.addEventListener("click", (click) => {
			if (dragged) {
				click.stopImmediatePropagation();
			}
		}, { once: true, capture: true });
	});
	handle.addEventListener("keydown", (event) => {
		if (event.key in STEPS) {
			event.preventDefault();
			onMove(position() + STEPS[event.key]);
			onStep();
		}
	});
}
