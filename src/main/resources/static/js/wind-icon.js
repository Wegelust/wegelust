/**
 * How the wind feels for the rider, as icons with a side of 24. The rider always goes up, and an arrow shows where the wind comes
 * from. That is a thin line, so that the rider stands out.
 */
export const WIND_ICON_SIZE = 24;
export const WIND_ARROW_WIDTH = 1.3;

const rider = (x, y) => `M${x} ${y}l5.2 11-5.2-2.8-5.2 2.8z`;
const ICONS = {
	HEAD: { rider: rider(12, 12), arrow: "M12 1.5V8.4M8.4 5.2L12 8.8 15.6 5.2" },
	TAIL: { rider: rider(12, 1), arrow: "M12 22.5V15.6M8.4 18.8L12 15.2 15.6 18.8" },
	LEFT: { rider: rider(17.5, 6.5), arrow: "M1.5 12H9M5.8 8.4L9.4 12 5.8 15.6" },
	RIGHT: { rider: rider(6.5, 6.5), arrow: "M22.5 12H15M18.2 8.4L14.6 12 18.2 15.6" },
};

/** The outlines of the `rider`, which is filled, and of the `arrow`, which is a line. Null if there is too little wind. */
export const windIcon = (effect) => ICONS[effect] ?? null;
