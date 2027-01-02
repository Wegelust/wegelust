/** Shorter waits are not shown, otherwise it would flicker. In milliseconds. */
const LONG = 400;
const SLOW = 3_500;

/**
 * Tells when something takes so long that it has to be shown, and when it is unusually slow. `onChange` is called at both times and
 * in the end, if there was something to show.
 */
export function createPatience(onChange) {
	let timers = [];
	let level = null;

	function reach(newLevel) {
		level = newLevel;
		onChange();
	}

	return {
		/** Null, "LONG" or "SLOW". */
		level: () => level,
		/** Goes on if it is already waiting. */
		start() {
			if (timers.length === 0) {
				timers = [setTimeout(reach, LONG, "LONG"), setTimeout(reach, SLOW, "SLOW")];
			}
		},
		stop() {
			timers.forEach(clearTimeout);
			timers = [];
			if (level) {
				reach(null);
			}
		},
	};
}
