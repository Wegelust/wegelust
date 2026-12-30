/** Seconds of one calculation, small enough for the springs to stay stable. */
const STEP = 1 / 120;
/** The spring that pulls the crown back, and how fast it calms down. One for tilting, one for lifting. */
const TILT = { spring: 110, damping: 3.4, limit: 16 };
const LIFT = { spring: 120, damping: 4, limit: 2.5 };
/** How far the crown is moved down, in units of the drawing. That leaves a small gap to the heart. */
const SEAT = 1.3;
/** From the middle of the crown to where the heart is highest. A tilted crown is raised, so that it does not touch the heart there. */
const HALF_WIDTH = 13;
/** How much of its speed is left when the crown falls back onto the heart. */
const BOUNCE = 0.4;
/** Degrees that the crown leans back on a vertical wall. */
const LEAN = 9;
/** How strongly turning, getting faster and hilltops act on the crown. */
const TURNING = 550;
const ACCELERATION = 450;
const HILLTOP = 450;
/** Radians per second. More would come from jumps, for example to the next mountain. */
const MAX_TURN = 2.5;
/** Seconds to smooth the slope, which has many small corners. */
const SMOOTHING = 0.08;

const limit = (value, max) => Math.min(Math.max(value, -max), max);
/** Never reaches the maximum, so that the crown does not stop suddenly. */
const softLimit = (value, max) => max * Math.tanh(value / max);

/**
 * A crown that lies loosely on the heart: it lags behind when the heart turns or gets faster, lifts off on hilltops, where
 * the heart drops away below it, and falls back with a little bounce.
 */
export function createCrown() {
	/** Degrees, forwards is positive. */
	let tilt = 0;
	let tiltSpeed = 0;
	/** In units of the drawing. */
	let lift = 0;
	let liftSpeed = 0;
	let turn = 0;
	let last = null;

	return {
		/**
		 * @param slope in radians, uphill is positive
		 * @param speed in widths of the heart per second
		 */
		move(seconds, slope, speed) {
			if (seconds <= 0) {
				return;
			}
			const turned = last ? limit((slope - last.slope) / seconds, MAX_TURN) : 0;
			const acceleration = last ? limit((speed - last.speed) / seconds, 1) : 0;
			last = { slope, speed };
			turn += (turned - turn) * Math.min(seconds / SMOOTHING, 1);
			const steps = Math.ceil(seconds / STEP);
			const time = seconds / steps;
			for (let i = 0; i < steps; i++) {
				// turning uphill lifts the front of the heart, the crown stays behind and tips forwards
				tiltSpeed += (TURNING * turn - ACCELERATION * acceleration - TILT.spring * (tilt + LEAN * Math.sin(slope))
					- TILT.damping * tiltSpeed) * time;
				tilt += tiltSpeed * time;
				liftSpeed += (-HILLTOP * speed * turn - LIFT.spring * lift - LIFT.damping * liftSpeed) * time;
				lift += liftSpeed * time;
				if (lift < 0) {
					lift = 0;
					liftSpeed = Math.max(-liftSpeed, 0) * BOUNCE;
				}
			}
		},
		/** On the next mountain the slope is another one, but nothing has turned. */
		forgetSlope() {
			last = null;
		},
		/** For the crown in the drawing of the heart. It tips around the middle of its lower edge. */
		transform() {
			const angle = softLimit(tilt, TILT.limit);
			const raised = softLimit(lift, LIFT.limit) + HALF_WIDTH * Math.abs(Math.sin(angle * Math.PI / 180));
			return `translate(0 ${(SEAT - raised).toFixed(2)}) rotate(${angle.toFixed(2)} 32 5)`;
		},
	};
}
