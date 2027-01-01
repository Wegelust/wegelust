package de.wegelust.geo;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Projects many points onto the same line. The result is the same as that of {@link Geo#project}, but only the parts of the line
 * that may be close enough are looked at.
 */
public final class LineIndex {

	/** So many segments are looked at one after the other. */
	private static final int LEAF = 16;
	/** The distance to a box is calculated in another way than that to a segment, so they may differ by less than this. */
	private static final double ROUNDING_METERS = 0.001;

	private final double[] lons;
	private final double[] lats;
	private final double[] distances;
	/** A binary tree: the box of each node contains those of 2 * node + 1 and 2 * node + 2. */
	private final double[] west;
	private final double[] south;
	private final double[] east;
	private final double[] north;

	/** @param cumulativeDistances from the start for every point of the line */
	public LineIndex(List<Coordinate> line, double[] cumulativeDistances) {
		this.lons = line.stream().mapToDouble(Coordinate::lon).toArray();
		this.lats = line.stream().mapToDouble(Coordinate::lat).toArray();
		this.distances = cumulativeDistances;
		int leaves = 1;
		while (leaves * LEAF < line.size()) {
			leaves *= 2;
		}
		int nodes = 2 * leaves - 1;
		this.west = new double[nodes];
		this.south = new double[nodes];
		this.east = new double[nodes];
		this.north = new double[nodes];
		if (line.size() > 1) {
			build(0, 1, line.size());
		}
	}

	/** Segments are called by the index of their end. */
	private void build(int node, int from, int to) {
		west[node] = Double.POSITIVE_INFINITY;
		south[node] = Double.POSITIVE_INFINITY;
		east[node] = Double.NEGATIVE_INFINITY;
		north[node] = Double.NEGATIVE_INFINITY;
		if (to - from <= LEAF) {
			for (int i = from - 1; i < to; i++) {
				west[node] = Math.min(west[node], lons[i]);
				south[node] = Math.min(south[node], lats[i]);
				east[node] = Math.max(east[node], lons[i]);
				north[node] = Math.max(north[node], lats[i]);
			}
			return;
		}
		int middle = (from + to) >>> 1;
		build(2 * node + 1, from, middle);
		build(2 * node + 2, middle, to);
		for (int child = 2 * node + 1; child <= 2 * node + 2; child++) {
			west[node] = Math.min(west[node], west[child]);
			south[node] = Math.min(south[node], south[child]);
			east[node] = Math.max(east[node], east[child]);
			north[node] = Math.max(north[node], north[child]);
		}
	}

	/** Closest position on the line, or null if it is farther away than that. */
	public Geo.@Nullable Projection project(Coordinate point, double maxMeters) {
		if (lons.length < 2) {
			return null;
		}
		Search search = new Search(point, maxMeters);
		search.visit(0, 1, lons.length);
		return search.segment == 0 ? null : new Geo.Projection(search.best, search.along);
	}

	private final class Search {

		private final double lon;
		private final double lat;
		private final double lonScale;
		private double best;
		private double along;
		/** 0 if there is none yet. */
		private int segment;

		private Search(Coordinate point, double maxMeters) {
			this.lon = point.lon();
			this.lat = point.lat();
			this.lonScale = Geo.lonScale(point);
			this.best = maxMeters;
		}

		private void visit(int node, int from, int to) {
			if (metersTo(node) > best + ROUNDING_METERS) {
				return;
			}
			if (to - from <= LEAF) {
				for (int i = from; i < to; i++) {
					compare(i);
				}
				return;
			}
			int middle = (from + to) >>> 1;
			// what is found in the closer half mostly makes the other one unnecessary
			if (metersTo(2 * node + 1) <= metersTo(2 * node + 2)) {
				visit(2 * node + 1, from, middle);
				visit(2 * node + 2, middle, to);
			} else {
				visit(2 * node + 2, middle, to);
				visit(2 * node + 1, from, middle);
			}
		}

		private double metersTo(int node) {
			double x = Math.max(0, Math.max(west[node] - lon, lon - east[node])) * lonScale;
			double y = Math.max(0, Math.max(south[node] - lat, lat - north[node])) * Geo.METERS_PER_DEGREE;
			return Math.sqrt(x * x + y * y);
		}

		/** Where the line leads past the point several times, the first time counts. */
		private void compare(int i) {
			double ax = (lons[i - 1] - lon) * lonScale;
			double ay = (lats[i - 1] - lat) * Geo.METERS_PER_DEGREE;
			double bx = (lons[i] - lon) * lonScale;
			double by = (lats[i] - lat) * Geo.METERS_PER_DEGREE;
			double t = Geo.closestFraction(ax, ay, bx, by);
			double distance = Math.hypot(ax + t * (bx - ax), ay + t * (by - ay));
			if (distance < best || distance == best && (segment == 0 || i < segment)) {
				best = distance;
				segment = i;
				along = distances[i - 1] + t * (distances[i] - distances[i - 1]);
			}
		}
	}
}
