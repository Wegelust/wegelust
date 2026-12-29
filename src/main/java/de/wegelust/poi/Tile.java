package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** A part of a fixed grid, in Central Europe about 11 km wide and high. */
record Tile(int x, int y) {

	private static final double WIDTH = 0.15;
	private static final double HEIGHT = 0.1;
	private static final double METERS_PER_DEGREE = 111_000;
	/** Distance between the checked positions on a line. */
	private static final double STEP_METERS = 1000;

	static Tile of(Coordinate point) {
		return new Tile((int) Math.floor(point.lon() / WIDTH), (int) Math.floor(point.lat() / HEIGHT));
	}

	/** All tiles with a part that is closer to the line than the distance, and maybe a few more. */
	static Set<Tile> near(List<Coordinate> line, double maxDistanceMeters) {
		Set<Tile> tiles = new LinkedHashSet<>();
		for (int i = 0; i < line.size(); i++) {
			Coordinate to = line.get(i);
			Coordinate from = line.get(Math.max(0, i - 1));
			int steps = Math.max(1, (int) Math.ceil(Geo.distance(from, to) / STEP_METERS));
			for (int step = 1; step <= steps; step++) {
				double part = (double) step / steps;
				addAround(tiles, from.lon() + part * (to.lon() - from.lon()), from.lat() + part * (to.lat() - from.lat()),
					maxDistanceMeters + STEP_METERS / 2);
			}
		}
		return tiles;
	}

	private static void addAround(Set<Tile> tiles, double lon, double lat, double meters) {
		double latMargin = meters / METERS_PER_DEGREE;
		double lonMargin = latMargin / Math.cos(Math.toRadians(lat));
		Tile min = of(new Coordinate(lon - lonMargin, lat - latMargin));
		Tile max = of(new Coordinate(lon + lonMargin, lat + latMargin));
		for (int x = min.x; x <= max.x; x++) {
			for (int y = min.y; y <= max.y; y++) {
				tiles.add(new Tile(x, y));
			}
		}
	}

	/** Bounding boxes in the syntax of Overpass. Tiles next to each other share one. */
	static List<String> boxes(Collection<Tile> tiles) {
		List<String> boxes = new ArrayList<>();
		for (int y : new TreeSet<>(tiles.stream().map(Tile::y).toList())) {
			TreeSet<Integer> row = new TreeSet<>(tiles.stream().filter(tile -> tile.y == y).map(Tile::x).toList());
			while (!row.isEmpty()) {
				int first = row.pollFirst();
				int last = first;
				while (row.remove(last + 1)) {
					last++;
				}
				boxes.add(String.format(Locale.ROOT, "(%.2f,%.2f,%.2f,%.2f)",
					y * HEIGHT, first * WIDTH, (y + 1) * HEIGHT, (last + 1) * WIDTH));
			}
		}
		return boxes;
	}
}
