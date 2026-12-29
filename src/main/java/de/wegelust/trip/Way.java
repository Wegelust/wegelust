package de.wegelust.trip;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;
import de.wegelust.routing.DeadEnds;
import de.wegelust.routing.RoutingProvider.Leg;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * A calculated way from the start to the destination, without lodgings.
 *
 * @param via          points that keep the route on this way, without start and destination
 * @param viaDistances where they are, in meters from the start
 * @param distances    from the start for every point of the line
 * @param ascents      from the start for every point of the line
 * @param cells        where it leads along, to compare it with others
 */
record Way(List<Coordinate> via, List<Double> viaDistances, List<Coordinate> line, double[] distances, double[] ascents,
		   Set<Cell> cells) {

	static Way of(List<Leg> legs) {
		List<Leg> remaining = DeadEnds.remove(legs).stream().filter(leg -> leg.coordinates().size() > 1).toList();
		List<Coordinate> line = new ArrayList<>();
		List<Double> ascents = new ArrayList<>();
		List<Integer> joints = new ArrayList<>();
		double ascent = 0;
		for (Leg leg : remaining) {
			double[] along = Geo.cumulativeAscents(leg.coordinates());
			double total = along[along.length - 1];
			boolean connected = !line.isEmpty() && line.getLast().equals(leg.coordinates().getFirst());
			for (int i = connected ? 1 : 0; i < along.length; i++) {
				line.add(leg.coordinates().get(i));
				// the routing service filters elevations differently, so only the proportions are used
				double part = total == 0 ? (double) i / (along.length - 1) : along[i] / total;
				ascents.add(ascent + part * leg.ascentMeters());
			}
			ascent += leg.ascentMeters();
			joints.add(line.size() - 1);
		}
		double[] distances = Geo.cumulativeDistances(line);
		List<Integer> between = joints.subList(0, Math.max(0, joints.size() - 1));
		return new Way(between.stream().map(line::get).toList(), between.stream().map(index -> distances[index]).toList(),
			line, distances, ascents.stream().mapToDouble(Double::doubleValue).toArray(), Grid.cells(line));
	}

	double distance() {
		return distances[distances.length - 1];
	}

	double ascent() {
		return ascents[ascents.length - 1];
	}

	/** Ascent up to this distance from the start. */
	double ascentAt(double meters) {
		int index = Arrays.binarySearch(distances, meters);
		if (index >= 0) {
			return ascents[index];
		}
		int next = -index - 1;
		if (next == 0) {
			return 0;
		}
		if (next == distances.length) {
			return ascent();
		}
		double part = (meters - distances[next - 1]) / (distances[next] - distances[next - 1]);
		return ascents[next - 1] + part * (ascents[next] - ascents[next - 1]);
	}

	/** The part of the line between two distances from the start. */
	List<Coordinate> part(double fromMeters, double toMeters) {
		List<Coordinate> part = new ArrayList<>();
		for (int i = 0; i < distances.length; i++) {
			if (distances[i] >= fromMeters && distances[i] <= toMeters) {
				part.add(line.get(i));
			}
		}
		return part;
	}

	double similarity(Way other) {
		return Grid.similarity(cells, other.cells);
	}
}
