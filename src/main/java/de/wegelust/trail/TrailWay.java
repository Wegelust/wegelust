package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A way from OpenStreetMap that is a trail for mountain bikes. A trail often consists of several ones.
 *
 * @param level    from 0 to 6, like in the tag "mtb:scale"
 * @param oneway   only in the direction of the line
 * @param forBikes made for bikes, or at least explicitly meant for them
 */
public record TrailWay(long id, @Nullable String name, int level, boolean oneway, boolean forBikes, List<Coordinate> line) {

	Coordinate first() {
		return line.getFirst();
	}

	Coordinate last() {
		return line.getLast();
	}
}
