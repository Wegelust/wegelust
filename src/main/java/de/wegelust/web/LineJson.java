package de.wegelust.web;

import de.wegelust.geo.Coordinate;

import java.util.List;
import java.util.Map;

/** Lines as the map expects them. */
final class LineJson {

	private LineJson() {
	}

	static Map<String, Object> lineString(List<Coordinate> line) {
		return Map.of("type", "LineString", "coordinates", line.stream()
			.map(point -> new double[]{round(point.lon()), round(point.lat())})
			.toList());
	}

	static List<double[]> toArrays(List<Coordinate> coordinates) {
		return coordinates.stream().map(Coordinate::toArray).toList();
	}

	static Map<String, Object> featureCollection(List<Map<String, Object>> features) {
		return Map.of("type", "FeatureCollection", "features", features);
	}

	/** Five decimals are about one meter. */
	private static double round(double degrees) {
		return Math.round(degrees * 1e5) / 1e5;
	}
}
