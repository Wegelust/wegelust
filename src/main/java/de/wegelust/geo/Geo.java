package de.wegelust.geo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;

/** Calculations on polylines. All distances are in meters. */
public final class Geo {

	private static final int MAX_POINTS = 200_000;
	private static final double MAX_LENGTH_METERS = 10_000_000;
	private static final double EARTH_RADIUS = 6_371_008.8;
	static final double METERS_PER_DEGREE = Math.toRadians(1) * EARTH_RADIUS;

	/** Climbs smaller than this are treated as noise of the recording device. */
	private static final double ASCENT_THRESHOLD = 5;

	private Geo() {
	}

	public static double distance(Coordinate a, Coordinate b) {
		double dLat = Math.toRadians(b.lat() - a.lat());
		double dLon = Math.toRadians(b.lon() - a.lon());
		double h = Math.pow(Math.sin(dLat / 2), 2)
			+ Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat())) * Math.pow(Math.sin(dLon / 2), 2);
		return 2 * EARTH_RADIUS * Math.asin(Math.min(1, Math.sqrt(h)));
	}

	/** Distance from the start for every point of the line. */
	public static double[] cumulativeDistances(List<Coordinate> line) {
		double[] distances = new double[line.size()];
		for (int i = 1; i < distances.length; i++) {
			distances[i] = distances[i - 1] + distance(line.get(i - 1), line.get(i));
		}
		return distances;
	}

	public static double length(List<Coordinate> line) {
		return line.isEmpty() ? 0 : cumulativeDistances(line)[line.size() - 1];
	}

	public static double ascent(List<Coordinate> line) {
		return line.isEmpty() ? 0 : cumulativeAscents(line)[line.size() - 1];
	}

	/** Ascent from the start for every point of the line. */
	public static double[] cumulativeAscents(List<Coordinate> line) {
		double[] ascents = new double[line.size()];
		double ascent = 0;
		Double low = null;
		Double high = null;
		for (int i = 0; i < ascents.length; i++) {
			Double elevation = line.get(i).elevation();
			if (elevation != null) {
				if (low == null) {
					low = elevation;
					high = elevation;
				} else if (elevation > high) {
					high = elevation;
				} else if (high - elevation >= ASCENT_THRESHOLD) {
					ascent += climb(low, high);
					low = elevation;
					high = elevation;
				} else if (high - low < ASCENT_THRESHOLD && elevation < low) {
					low = elevation;
					high = elevation;
				}
			}
			ascents[i] = low == null ? 0 : ascent + climb(low, high);
		}
		return ascents;
	}

	private static double climb(double low, double high) {
		return high - low >= ASCENT_THRESHOLD ? high - low : 0;
	}

	/** The line between two distances from its start, with new points at both ends. */
	public static List<Coordinate> part(List<Coordinate> line, double fromMeters, double toMeters) {
		double[] distances = cumulativeDistances(line);
		List<Coordinate> part = new ArrayList<>();
		part.add(at(line, distances, fromMeters));
		for (int i = 0; i < distances.length; i++) {
			if (distances[i] > fromMeters && distances[i] < toMeters) {
				part.add(line.get(i));
			}
		}
		part.add(at(line, distances, toMeters));
		return part;
	}

	private static Coordinate at(List<Coordinate> line, double[] distances, double meters) {
		int next = 1;
		while (next < distances.length - 1 && distances[next] < meters) {
			next++;
		}
		double length = distances[next] - distances[next - 1];
		double share = length == 0 ? 0 : Math.clamp((meters - distances[next - 1]) / length, 0, 1);
		return between(line.get(next - 1), line.get(next), share);
	}

	/** @param share of the way from 0 (a) to 1 (b) */
	public static Coordinate between(Coordinate a, Coordinate b, double share) {
		Double elevation = a.elevation() == null || b.elevation() == null ? null
			: Double.valueOf(a.elevation() + share * (b.elevation() - a.elevation()));
		return new Coordinate(a.lon() + share * (b.lon() - a.lon()), a.lat() + share * (b.lat() - a.lat()), elevation);
	}

	/** A position not far away from the place, the angle is in radians. */
	public static Coordinate move(Coordinate place, double meters, double angle) {
		return new Coordinate(place.lon() + meters * Math.sin(angle) / (METERS_PER_DEGREE * Math.cos(Math.toRadians(place.lat()))),
			place.lat() + meters * Math.cos(angle) / METERS_PER_DEGREE);
	}

	/** Meters per degree of longitude. */
	static double lonScale(Coordinate point) {
		return METERS_PER_DEGREE * Math.cos(Math.toRadians(point.lat()));
	}

	/** Closest position on the line: how far away it is, and how far along the line it lies. For many points see {@link LineIndex}. */
	public static Projection project(Coordinate point, List<Coordinate> line, double[] cumulativeDistances) {
		double lonScale = lonScale(point);
		double best = Double.MAX_VALUE;
		double along = 0;
		for (int i = 1; i < line.size(); i++) {
			double ax = (line.get(i - 1).lon() - point.lon()) * lonScale;
			double ay = (line.get(i - 1).lat() - point.lat()) * METERS_PER_DEGREE;
			double bx = (line.get(i).lon() - point.lon()) * lonScale;
			double by = (line.get(i).lat() - point.lat()) * METERS_PER_DEGREE;
			double t = closestFraction(ax, ay, bx, by);
			double distance = Math.hypot(ax + t * (bx - ax), ay + t * (by - ay));
			if (distance < best) {
				best = distance;
				along = cumulativeDistances[i - 1] + t * (cumulativeDistances[i] - cumulativeDistances[i - 1]);
			}
		}
		return new Projection(best, along);
	}

	/** Position of the point closest to the origin on the segment a-b, from 0 (a) to 1 (b). */
	static double closestFraction(double ax, double ay, double bx, double by) {
		double dx = bx - ax;
		double dy = by - ay;
		double lengthSquared = dx * dx + dy * dy;
		return lengthSquared == 0 ? 0 : Math.clamp(-(ax * dx + ay * dy) / lengthSquared, 0, 1);
	}

	/**
	 * Douglas-Peucker: drops points that deviate less than the tolerance from the simplified line.
	 *
	 * @param maxGapMeters points that are left are not further apart, unless they were before
	 */
	public static List<Coordinate> simplify(List<Coordinate> line, double toleranceMeters, double maxGapMeters) {
		if (line.size() < 3) {
			return List.copyOf(line);
		}
		BitSet keep = new BitSet(line.size());
		keep.set(0);
		keep.set(line.size() - 1);
		Deque<int[]> ranges = new ArrayDeque<>();
		ranges.push(new int[]{0, line.size() - 1});
		while (!ranges.isEmpty()) {
			int[] range = ranges.pop();
			List<Coordinate> chord = List.of(line.get(range[0]), line.get(range[1]));
			double[] chordDistances = cumulativeDistances(chord);
			double farthest = toleranceMeters;
			int index = -1;
			for (int i = range[0] + 1; i < range[1]; i++) {
				double distance = project(line.get(i), chord, chordDistances).distance();
				if (distance > farthest) {
					farthest = distance;
					index = i;
				}
			}
			if (index != -1) {
				keep.set(index);
				ranges.push(new int[]{range[0], index});
				ranges.push(new int[]{index, range[1]});
			}
		}
		fillGaps(line, keep, maxGapMeters);
		return keep.stream().mapToObj(line::get).toList();
	}

	private static void fillGaps(List<Coordinate> line, BitSet keep, double maxGapMeters) {
		int last = 0;
		for (int i = 1; i < line.size(); i++) {
			if (last < i - 1 && distance(line.get(last), line.get(i)) > maxGapMeters) {
				last = i - 1;
				keep.set(last);
			}
			if (keep.get(i)) {
				last = i;
			}
		}
	}

	public record Projection(double distance, double along) {
	}

	/** Whether everything can be calculated for the line without occupying the server. No real tour is longer. */
	public static boolean isTooLong(List<Coordinate> line) {
		return line.size() > MAX_POINTS || length(line) > MAX_LENGTH_METERS;
	}
}
