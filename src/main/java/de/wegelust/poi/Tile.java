package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** A part of a fixed grid, in Central Europe about 11 km wide and high. */
record Tile(int x, int y) {

	private static final double WIDTH = 0.15;
	private static final double HEIGHT = 0.1;
	private static final double MAX_LATITUDE = 80;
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
		// at the poles it would be infinite, nobody rides there
		double lonMargin = latMargin / Math.cos(Math.toRadians(Math.clamp(lat, -MAX_LATITUDE, MAX_LATITUDE)));
		Tile min = of(new Coordinate(lon - lonMargin, lat - latMargin));
		Tile max = of(new Coordinate(lon + lonMargin, lat + latMargin));
		for (int x = min.x; x <= max.x; x++) {
			for (int y = min.y; y <= max.y; y++) {
				tiles.add(new Tile(x, y));
			}
		}
	}
}
