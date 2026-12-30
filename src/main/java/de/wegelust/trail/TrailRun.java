package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;

import java.util.ArrayList;
import java.util.List;

/**
 * A trail from its beginning to its end.
 *
 * @param ways in the order in which the line follows them
 */
public record TrailRun(List<TrailWay> ways, List<Coordinate> line, double length) {

	static TrailRun of(List<TrailWay> ways) {
		List<Coordinate> line = new ArrayList<>();
		for (TrailWay way : ways) {
			line.addAll(line.isEmpty() ? way.line() : way.line().subList(1, way.line().size()));
		}
		return new TrailRun(List.copyOf(ways), List.copyOf(line), Geo.length(line));
	}

	/** Whether it is only possible in the direction of the line. */
	public boolean oneway() {
		return ways.stream().anyMatch(TrailWay::oneway);
	}
}
