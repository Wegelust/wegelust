package de.wegelust.heatmap;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Tells which ways have been ridden before. */
public final class RiddenWays {

	private final Map<Cell, Integer> ridesByCell;
	/** Includes the neighbouring cells, because GPS positions are not exact. */
	private final Set<Cell> known = new HashSet<>();

	private RiddenWays(Map<Cell, Integer> ridesByCell) {
		this.ridesByCell = ridesByCell;
		for (Cell cell : ridesByCell.keySet()) {
			for (int x = -1; x <= 1; x++) {
				for (int y = -1; y <= 1; y++) {
					known.add(new Cell(cell.x() + x, cell.y() + y));
				}
			}
		}
	}

	public static RiddenWays of(List<List<Coordinate>> rides) {
		Map<Cell, Integer> ridesByCell = new HashMap<>();
		for (List<Coordinate> ride : rides) {
			Set<Cell> cells = new HashSet<>();
			Grid.resample(ride).forEach(part -> part.forEach(point -> cells.add(Cell.of(point))));
			cells.forEach(cell -> ridesByCell.merge(cell, 1, Integer::sum));
		}
		return new RiddenWays(ridesByCell);
	}

	public boolean isEmpty() {
		return known.isEmpty();
	}

	/** Part of the line that has been ridden before, from 0 to 1. */
	public double share(List<Coordinate> line) {
		List<Coordinate> points = Grid.resample(line).stream().flatMap(List::stream).toList();
		return points.isEmpty() ? 0
			: (double) points.stream().filter(point -> known.contains(Cell.of(point))).count() / points.size();
	}

	/** The place in the surroundings that was visited by most rides. */
	public Optional<Coordinate> mostRiddenNear(Coordinate point, double maxDistanceMeters) {
		Coordinate best = null;
		int bestRides = 0;
		double bestDistance = 0;
		for (Map.Entry<Cell, Integer> entry : ridesByCell.entrySet()) {
			if (entry.getValue() < bestRides) {
				continue;
			}
			Coordinate center = entry.getKey().center();
			double distance = Geo.distance(point, center);
			if (distance <= maxDistanceMeters && (entry.getValue() > bestRides || distance < bestDistance)) {
				best = center;
				bestRides = entry.getValue();
				bestDistance = distance;
			}
		}
		return Optional.ofNullable(best);
	}
}
