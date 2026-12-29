package de.wegelust.geo;

import org.jspecify.annotations.Nullable;

/** WGS84 position. The elevation in meters is optional, GPX files do not always contain it. */
public record Coordinate(double lon, double lat, @Nullable Double elevation) {

	public Coordinate(double lon, double lat) {
		this(lon, lat, null);
	}

	/** GeoJSON order: longitude, latitude and, if known, elevation. */
	public double[] toArray() {
		return elevation == null ? new double[]{lon, lat} : new double[]{lon, lat, elevation};
	}

	public static Coordinate fromArray(double[] values) {
		if (values.length < 2 || !isValid(values[0], values[1])) {
			throw new IllegalArgumentException("Invalid coordinate");
		}
		return new Coordinate(values[0], values[1], values.length > 2 ? values[2] : null);
	}

	public static boolean isValid(double lon, double lat) {
		return lon >= -180 && lon <= 180 && lat >= -90 && lat <= 90;
	}
}
