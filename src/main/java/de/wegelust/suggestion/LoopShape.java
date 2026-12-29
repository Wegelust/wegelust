package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/** The points between start and end of a round trip, in meters east and north of the start. */
record LoopShape(List<Offset> points) {

	private static final int POINTS = 3;
	/** Roads are longer than the straight lines between the points. */
	private static final double DETOUR = 1.25;
	private static final double METERS_PER_DEGREE = 111_195;

	/** A circle through the start whose center lies in the given direction (radians, clockwise from north). */
	static LoopShape circle(double bearing, double length, RandomGenerator random) {
		double radius = length / DETOUR / (2 * Math.PI);
		int direction = random.nextBoolean() ? 1 : -1;
		List<Offset> points = new ArrayList<>();
		for (int i = 1; i <= POINTS; i++) {
			double angle = bearing + Math.PI + direction * i * 2 * Math.PI / (POINTS + 1);
			points.add(new Offset(radius * (Math.sin(bearing) + Math.sin(angle)),
				radius * (Math.cos(bearing) + Math.cos(angle))));
		}
		return new LoopShape(points);
	}

	/** @param waypoints including the start as first element */
	static LoopShape of(List<Coordinate> waypoints) {
		Coordinate start = waypoints.getFirst();
		return new LoopShape(waypoints.stream().skip(1)
			.map(point -> new Offset((point.lon() - start.lon()) * metersPerLongitude(start),
				(point.lat() - start.lat()) * METERS_PER_DEGREE))
			.toList());
	}

	/** A similar shape: resized, slightly turned, longer or wider, and with moved points. */
	LoopShape vary(double scale, RandomGenerator random) {
		double axis = Math.atan2(points.stream().mapToDouble(Offset::east).sum(),
			points.stream().mapToDouble(Offset::north).sum());
		double turned = axis + random.nextGaussian(0, 0.2);
		double stretch = Math.exp(random.nextGaussian(0, 0.2));
		double shift = 0.12 * scale * points.stream().mapToDouble(p -> Math.hypot(p.east, p.north)).average().orElse(0);
		return new LoopShape(points.stream().map(point -> {
			double along = (point.east * Math.sin(axis) + point.north * Math.cos(axis)) * scale * stretch;
			double across = (point.east * Math.cos(axis) - point.north * Math.sin(axis)) * scale / stretch;
			return new Offset(
				along * Math.sin(turned) + across * Math.cos(turned) + random.nextGaussian(0, shift),
				along * Math.cos(turned) - across * Math.sin(turned) + random.nextGaussian(0, shift));
		}).toList());
	}

	List<Coordinate> toCoordinates(Coordinate start) {
		return points.stream()
			.map(point -> new Coordinate(start.lon() + point.east / metersPerLongitude(start),
				start.lat() + point.north / METERS_PER_DEGREE))
			.toList();
	}

	private static double metersPerLongitude(Coordinate start) {
		return METERS_PER_DEGREE * Math.cos(Math.toRadians(start.lat()));
	}

	record Offset(double east, double north) {
	}
}
