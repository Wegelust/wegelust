package de.wegelust.departure;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * About a kilometer of a ride, short enough to have the same weather and light everywhere.
 *
 * @param start  when it begins
 * @param middle when its middle is reached, which is at the place
 * @param east   and north are the mean of all directions in it, weighted by length. Together they have a length of 1 if it is
 *               straight, and less the more it winds.
 */
public record RideSection(RideDay day, double fromMeters, double toMeters, ZonedDateTime start, ZonedDateTime middle,
						  Coordinate place, double east, double north) {

	private static final double LENGTH = 1000;
	/** Of very long routes the sections become longer instead. */
	private static final int MAX_COUNT = 2000;

	/** No section is part of two days. */
	public static List<RideSection> of(List<Coordinate> line, Arrivals arrivals) {
		double[] distances = Geo.cumulativeDistances(line);
		double length = Math.max(LENGTH, distances[distances.length - 1] / MAX_COUNT);
		List<RideSection> sections = new ArrayList<>();
		Walk walk = new Walk(line, distances);
		for (RideDay day : arrivals.days()) {
			double total = day.toMeters() - day.fromMeters();
			if (total <= 0) {
				continue;
			}
			int count = (int) Math.max(1, Math.round(total / length));
			for (int i = 0; i < count; i++) {
				double from = day.fromMeters() + total * i / count;
				double to = day.fromMeters() + total * (i + 1) / count;
				double middle = (from + to) / 2;
				double[] first = walk.to(middle);
				Coordinate place = walk.place();
				double[] second = walk.to(to);
				sections.add(new RideSection(day, from, to, arrivals.at(day, from), arrivals.at(day, middle), place,
					(first[0] + second[0]) / (to - from), (first[1] + second[1]) / (to - from)));
			}
		}
		return sections;
	}

	/** Goes along the line once, so that long ones do not take longer than necessary. */
	private static final class Walk {

		private final List<Coordinate> line;
		private final double[] distances;
		private int next = 1;
		private double meters;

		Walk(List<Coordinate> line, double[] distances) {
			this.line = line;
			this.distances = distances;
		}

		/** How many meters it goes to the east and to the north until there. */
		double[] to(double target) {
			double[] moved = new double[2];
			while (meters < target) {
				double end = Math.min(target, distances[next]);
				double ridden = end - meters;
				if (ridden > 0) {
					double bearing = bearing(line.get(next - 1), line.get(next));
					moved[0] += ridden * Math.sin(bearing);
					moved[1] += ridden * Math.cos(bearing);
				}
				meters = end;
				if (end >= distances[next]) {
					if (next == distances.length - 1) {
						break;
					}
					next++;
				}
			}
			return moved;
		}

		Coordinate place() {
			double length = distances[next] - distances[next - 1];
			return Geo.between(line.get(next - 1), line.get(next), length == 0 ? 0 : Math.clamp((meters - distances[next - 1]) / length, 0, 1));
		}

		/** In radians from north, clockwise. Close enough for two points next to each other. */
		private static double bearing(Coordinate from, Coordinate to) {
			return Math.atan2((to.lon() - from.lon()) * Math.cos(Math.toRadians((from.lat() + to.lat()) / 2)), to.lat() - from.lat());
		}
	}
}
