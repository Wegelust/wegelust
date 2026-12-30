package de.wegelust.picture;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/** When a ride passed a point. */
final class PassingTime {

	/** Further away it is not clear which part of the ride is meant. */
	private static final double MAX_METERS = 200;
	/** Other points of the ride count as well if they are only so much further away than the nearest one. */
	private static final double TOLERANCE_METERS = 25;
	/** Points of the same passage are not further apart, measured along the ride. */
	private static final double SAME_PASSAGE_METERS = 300;

	private PassingTime() {
	}

	/** Null if the ride passed it several times or not at all. */
	static @Nullable Instant of(Coordinate point, List<Coordinate> line, List<@Nullable Instant> times) {
		if (times.size() != line.size()) {
			return null;
		}
		double[] away = line.stream().mapToDouble(position -> Geo.distance(point, position)).toArray();
		int nearest = 0;
		for (int i = 1; i < away.length; i++) {
			if (away[i] < away[nearest]) {
				nearest = i;
			}
		}
		if (away.length == 0 || away[nearest] > MAX_METERS) {
			return null;
		}
		double[] along = Geo.cumulativeDistances(line);
		double last = Double.NaN;
		for (int i = 0; i < away.length; i++) {
			if (away[i] <= away[nearest] + TOLERANCE_METERS) {
				if (along[i] - last > SAME_PASSAGE_METERS) {
					return null;
				}
				last = along[i];
			}
		}
		return times.get(nearest);
	}
}
