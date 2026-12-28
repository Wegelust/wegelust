/** Older steps are forgotten. */
const MAX_STEPS = 100;

const sameState = (a, b) => JSON.stringify(a) === JSON.stringify(b);

/**
 * Remembers the states of the planned route. A step has the `state` and the calculated `route`,
 * which is null until it is known, so that going back does not have to calculate it again.
 * `onChange` is called whenever something else can be undone, redone or reset.
 */
export function createHistory(onChange) {
	let initial = { state: null, route: null };
	let steps = [initial];
	let position = 0;

	const current = () => steps[position];

	function add(step) {
		// a change after going back replaces what could have been redone
		steps = [...steps.slice(0, position + 1), step].slice(-MAX_STEPS - 1);
		position = steps.length - 1;
		onChange();
	}

	function go(to) {
		position = to;
		onChange();
	}

	return {
		current,
		start(state) {
			initial = { state, route: null };
			steps = [initial];
			go(0);
		},
		/** Adds a step, unless nothing has changed. The route is passed if the change does not affect it. */
		record(state, route = null) {
			if (!sameState(state, current().state)) {
				add({ state, route });
			}
		},
		canUndo: () => position > 0,
		canRedo: () => position < steps.length - 1,
		canReset: () => !sameState(current().state, initial.state),
		undo: () => go(position - 1),
		redo: () => go(position + 1),
		/** Going back to the beginning is a step as well, so it can be undone. */
		reset: () => add(initial),
	};
}
