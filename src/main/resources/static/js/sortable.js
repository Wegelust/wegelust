const THRESHOLD = 4;

/**
 * Lets the user drag the items of a list up and down. `onMove` receives the old and the new index,
 * `onEnd` is called after each drag, also if nothing has moved.
 * Works with mouse, pen and touch. Elements with `data-no-drag` do not start a drag.
 */
export function makeSortable(list, itemSelector, onMove, onEnd = () => {}) {
	list.addEventListener("pointerdown", (event) => {
		const item = event.target.closest(itemSelector);
		const items = [...list.querySelectorAll(itemSelector)];
		if (event.button !== 0 || !event.isPrimary || !item || items.length < 2 || event.target.closest("[data-no-drag]")) {
			return;
		}
		const from = items.indexOf(item);
		// relative to the list, which may be scrolled during the drag
		const top = () => list.getBoundingClientRect().top;
		const start = event.clientY - top();
		const boxes = items.map((element) => {
			const box = element.getBoundingClientRect();
			return { top: box.top - top(), bottom: box.bottom - top(), middle: (box.top + box.bottom) / 2 - top() };
		});
		const listeners = new AbortController();
		const { signal } = listeners;
		let to = from;
		let dragging = false;

		function finish(moved) {
			listeners.abort();
			items.forEach((element) => element.style.removeProperty("translate"));
			item.classList.remove("is-dragged");
			list.classList.remove("is-sorting");
			if (!dragging) {
				return;
			}
			// the end of a drag is not a click
			const suppress = (click) => {
				click.stopPropagation();
				click.preventDefault();
			};
			window.addEventListener("click", suppress, { capture: true, once: true });
			setTimeout(() => window.removeEventListener("click", suppress, { capture: true }));
			if (moved && to !== from) {
				onMove(from, to);
			}
			onEnd();
		}

		window.addEventListener("pointermove", (move) => {
			if (move.pointerId !== event.pointerId) {
				return;
			}
			if (!item.isConnected) {
				finish(false);
				return;
			}
			const offset = move.clientY - top() - start;
			if (!dragging) {
				if (Math.abs(offset) < THRESHOLD) {
					return;
				}
				dragging = true;
				item.setPointerCapture(event.pointerId);
				item.classList.add("is-dragged");
				list.classList.add("is-sorting");
			}
			const before = boxes.slice(0, from).filter((box) => box.middle < boxes[from].top + offset).length;
			const after = boxes.slice(from + 1).filter((box) => box.middle < boxes[from].bottom + offset).length;
			to = before + after;
			items.forEach((element, index) => {
				let shift = 0;
				if (index === from) {
					shift = Math.min(Math.max(offset, boxes[0].top - boxes[from].top), boxes.at(-1).bottom - boxes[from].bottom);
				} else if (index > from && index <= to) {
					shift = boxes[index - 1].top - boxes[index].top;
				} else if (index < from && index >= to) {
					shift = boxes[index + 1].top - boxes[index].top;
				}
				element.style.translate = `0 ${shift}px`;
			});
		}, { signal });
		window.addEventListener("pointerup", (up) => up.pointerId === event.pointerId && finish(true), { signal });
		window.addEventListener("pointercancel", (cancel) => cancel.pointerId === event.pointerId && finish(false), { signal });
		window.addEventListener("keydown", (key) => key.key === "Escape" && finish(false), { signal });
	});
}
