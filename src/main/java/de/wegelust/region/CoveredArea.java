package de.wegelust.region;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.util.GeometryFixer;
import org.locationtech.jts.operation.overlayng.OverlayNGRobust;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What all regions cover together. Neighbouring ones overlap, here they are merged.
 *
 * @param polygons each with its outer ring first, followed by its holes. Rings consist of longitude and latitude
 */
public record CoveredArea(List<CoveredRegion> regions, List<List<List<double[]>>> polygons) {

	private static final GeometryFactory FACTORY = new GeometryFactory();
	/** In square degrees. Outlines do not fit together exactly, the gaps between them are no holes. */
	private static final double SMALLEST_HOLE = 0.01;

	/** @param bounds west, south, east and north */
	public record CoveredRegion(String name, double[] bounds) {
	}

	static List<List<List<double[]>>> merge(List<Outline> outlines) {
		Geometry merged = union(outlines);
		List<List<List<double[]>>> polygons = new ArrayList<>();
		for (int i = 0; i < merged.getNumGeometries(); i++) {
			if (merged.getGeometryN(i) instanceof Polygon polygon && !polygon.isEmpty()) {
				polygons.add(rings(polygon));
			}
		}
		return polygons;
	}

	static Geometry union(List<Outline> outlines) {
		return outlines.isEmpty() ? FACTORY.createPolygon() : OverlayNGRobust.union(outlines.stream().map(CoveredArea::geometry).toList());
	}

	/** A ring inside of another one is a hole. */
	static Geometry geometry(Outline outline) {
		Geometry geometry = FACTORY.createPolygon();
		for (double[] ring : outline.rings()) {
			geometry = geometry.symDifference(GeometryFixer.fix(FACTORY.createPolygon(closed(ring))));
		}
		return geometry;
	}

	private static Coordinate[] closed(double[] ring) {
		List<Coordinate> points = new ArrayList<>();
		for (int i = 0; i < ring.length; i += 2) {
			points.add(new Coordinate(ring[i], ring[i + 1]));
		}
		if (!points.getFirst().equals2D(points.getLast())) {
			points.add(points.getFirst().copy());
		}
		return points.toArray(Coordinate[]::new);
	}

	private static List<List<double[]>> rings(Polygon polygon) {
		List<List<double[]>> rings = new ArrayList<>();
		rings.add(points(polygon.getExteriorRing()));
		for (int i = 0; i < polygon.getNumInteriorRing(); i++) {
			LinearRing hole = polygon.getInteriorRingN(i);
			if (FACTORY.createPolygon(hole).getArea() >= SMALLEST_HOLE) {
				rings.add(points(hole));
			}
		}
		return rings;
	}

	private static List<double[]> points(LinearRing ring) {
		return Arrays.stream(ring.getCoordinates()).map(point -> new double[]{point.x, point.y}).toList();
	}
}
