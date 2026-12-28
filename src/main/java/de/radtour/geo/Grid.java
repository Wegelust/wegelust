package de.radtour.geo;

import java.util.ArrayList;
import java.util.List;

/** Divides the map into cells of about 30 m, to find lines that follow the same way. */
public final class Grid {

	public static final double STEP_METERS = 25;
	private static final double CELL_LAT = 0.00027;
	private static final double CELL_LON = 0.00042;
	/** Larger jumps are pauses in the recording, not a way that was ridden. */
	private static final double MAX_JUMP_METERS = 1000;

	private Grid() {
	}

	/** Evenly spaced points, split at jumps. */
	public static List<List<Coordinate>> resample(List<Coordinate> line) {
		List<List<Coordinate>> parts = new ArrayList<>();
		List<Coordinate> part = new ArrayList<>();
		Coordinate last = null;
		for (Coordinate point : line) {
			if (last == null) {
				part.add(point);
				last = point;
				continue;
			}
			double distance = Geo.distance(last, point);
			if (distance > MAX_JUMP_METERS) {
				parts.add(part);
				part = new ArrayList<>(List.of(point));
				last = point;
			} else if (distance >= STEP_METERS) {
				int steps = (int) (distance / STEP_METERS);
				for (int i = 1; i <= steps; i++) {
					double t = (double) i / steps;
					part.add(new Coordinate(last.lon() + t * (point.lon() - last.lon()),
						last.lat() + t * (point.lat() - last.lat())));
				}
				last = point;
			}
		}
		parts.add(part);
		return parts;
	}

	public record Cell(int x, int y) {

		public static Cell of(Coordinate point) {
			return new Cell((int) Math.floor(point.lon() / CELL_LON), (int) Math.floor(point.lat() / CELL_LAT));
		}

		public Coordinate center() {
			return new Coordinate((x + 0.5) * CELL_LON, (y + 0.5) * CELL_LAT);
		}
	}
}
