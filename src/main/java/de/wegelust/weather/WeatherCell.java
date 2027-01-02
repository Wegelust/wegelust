package de.wegelust.weather;

import de.wegelust.geo.Coordinate;

import java.util.Comparator;

/**
 * A part of a grid of 0.1 degrees, about 11 by 7 kilometers. Only its center is ever sent to the provider, so that it learns neither
 * an address nor the way.
 */
public record WeatherCell(int x, int y) implements Comparable<WeatherCell> {

	static final int PER_DEGREE = 10;

	private static final Comparator<WeatherCell> ORDER = Comparator.comparingInt(WeatherCell::x).thenComparingInt(WeatherCell::y);

	public static WeatherCell of(Coordinate place) {
		return new WeatherCell((int) Math.floor(place.lon() * PER_DEGREE), (int) Math.floor(place.lat() * PER_DEGREE));
	}

	/** Whether its center is on the map. Right at its edge it may not be. */
	boolean exists() {
		return Math.abs(lon()) <= 180 && Math.abs(lat()) <= 90;
	}

	public double lon() {
		return (x + 0.5) / PER_DEGREE;
	}

	public double lat() {
		return (y + 0.5) / PER_DEGREE;
	}

	@Override
	public int compareTo(WeatherCell other) {
		return ORDER.compare(this, other);
	}
}
