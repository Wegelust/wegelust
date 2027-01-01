package de.wegelust.region;

import de.wegelust.geo.Coordinate;

import java.util.ArrayList;
import java.util.List;

/** The area of a region. Consists of rings, those of holes are simply further rings. */
final class Outline {

	/** Longitude and latitude alternate. */
	private final List<double[]> rings;
	private double west = Double.POSITIVE_INFINITY;
	private double east = Double.NEGATIVE_INFINITY;
	private double south = Double.POSITIVE_INFINITY;
	private double north = Double.NEGATIVE_INFINITY;

	private Outline(List<double[]> rings) {
		this.rings = rings;
		for (double[] ring : rings) {
			for (int i = 0; i < ring.length; i += 2) {
				west = Math.min(west, ring[i]);
				east = Math.max(east, ring[i]);
				south = Math.min(south, ring[i + 1]);
				north = Math.max(north, ring[i + 1]);
			}
		}
	}

	/**
	 * Reads the format of Osmosis: a name, then for each ring its name, its points and END, and a last END.
	 *
	 * @throws IllegalArgumentException if it is something else
	 */
	static Outline parse(String poly) {
		List<double[]> rings = new ArrayList<>();
		List<Double> ring = null;
		for (String line : poly.lines().skip(1).map(String::strip).filter(line -> !line.isEmpty()).toList()) {
			if (line.equals("END")) {
				if (ring != null) {
					rings.add(ring.stream().mapToDouble(Double::doubleValue).toArray());
				}
				ring = null;
			} else if (ring == null) {
				ring = new ArrayList<>();
			} else {
				String[] point = line.split("\\s+");
				if (point.length != 2) {
					throw new IllegalArgumentException("Not an outline: " + line);
				}
				ring.add(Double.parseDouble(point[0]));
				ring.add(Double.parseDouble(point[1]));
			}
		}
		if (rings.isEmpty()) {
			throw new IllegalArgumentException("The outline is empty");
		}
		return new Outline(rings);
	}

	/** Longitude and latitude alternate. */
	List<double[]> rings() {
		return rings;
	}

	/** West, south, east and north. */
	double[] bounds() {
		return new double[]{west, south, east, north};
	}

	/** Counts how many edges are to the east of the point, an odd number means that it is inside. */
	boolean contains(Coordinate point) {
		double x = point.lon();
		double y = point.lat();
		if (x < west || x > east || y < south || y > north) {
			return false;
		}
		boolean inside = false;
		for (double[] ring : rings) {
			for (int i = 0, j = ring.length - 2; i < ring.length; j = i, i += 2) {
				if (ring[i + 1] > y != ring[j + 1] > y
					&& x < (ring[j] - ring[i]) * (y - ring[i + 1]) / (ring[j + 1] - ring[i + 1]) + ring[i]) {
					inside = !inside;
				}
			}
		}
		return inside;
	}
}
