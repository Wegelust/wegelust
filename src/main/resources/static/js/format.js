const kilometers = new Intl.NumberFormat("de-DE", { minimumFractionDigits: 1, maximumFractionDigits: 1 });
const integer = new Intl.NumberFormat("de-DE", { maximumFractionDigits: 0 });

export const formatKilometers = (meters) => `${kilometers.format(meters / 1000)} km`;
export const formatMeters = (meters) => `${integer.format(meters)} m`;
export const formatAscent = (meters) => `${integer.format(meters)} hm`;
export const formatSpeed = (kilometersPerHour) => `${kilometers.format(kilometersPerHour)} km/h`;
/** For axis labels: decimals only where they are needed. */
export const formatKilometersShort = (meters) =>
	`${(meters / 1000).toLocaleString("de-DE", { maximumFractionDigits: 1 })} km`;
export const formatGradient = (gradient) => `${integer.format(gradient * 100)} %`;
export function formatDuration(hours) {
	const minutes = Math.round(hours * 60);
	return minutes < 60 ? `${minutes} min` : `${Math.floor(minutes / 60)} h ${String(minutes % 60).padStart(2, "0")} min`;
}
