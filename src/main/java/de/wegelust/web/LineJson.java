package de.wegelust.web;

import de.wegelust.geo.Coordinate;
import org.springframework.util.DigestUtils;
import org.springframework.web.context.request.WebRequest;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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

	/** @param polygons each with its outer ring first, followed by its holes */
	static Map<String, Object> multiPolygon(List<List<List<double[]>>> polygons) {
		return Map.of("type", "MultiPolygon", "coordinates", polygons.stream()
			.map(rings -> rings.stream()
				.map(ring -> ring.stream().map(point -> new double[]{round(point[0]), round(point[1])}).toList())
				.toList())
			.toList());
	}

	static List<double[]> toArrays(List<Coordinate> coordinates) {
		return coordinates.stream().map(Coordinate::toArray).toList();
	}

	static Map<String, Object> featureCollection(List<Map<String, Object>> features) {
		return Map.of("type", "FeatureCollection", "features", features);
	}

	/**
	 * Whether the browser still has these lines, which are large. Then the answer is already complete.
	 *
	 * @param content everything the answer depends on
	 */
	static boolean isKnown(WebRequest request, Object... content) {
		String hash = DigestUtils.md5DigestAsHex(Arrays.toString(content).getBytes(StandardCharsets.UTF_8));
		// weak, because Tomcat does not compress the answer otherwise
		return request.checkNotModified("W/\"" + hash + "\"");
	}

	/** Five decimals are about one meter. */
	private static double round(double degrees) {
		return Math.round(degrees * 1e5) / 1e5;
	}
}
