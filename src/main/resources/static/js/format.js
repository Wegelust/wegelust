const kilometers = new Intl.NumberFormat("de-DE", { minimumFractionDigits: 1, maximumFractionDigits: 1 });
const integer = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 0 });

export const formatKilometers = (meters) => `${kilometers.format(meters / 1000)} km`;
export const formatMeters = (meters) => `${integer.format(meters)} m`;
export const formatAscent = (meters) => `${integer.format(meters)} hm`;
/** For axis labels: decimals only where they are needed. */
export const formatKilometersShort = (meters) =>
	`${(meters / 1000).toLocaleString("de-DE", { maximumFractionDigits: 1 })} km`;
