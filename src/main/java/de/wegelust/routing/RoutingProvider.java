package de.wegelust.routing;

import de.wegelust.geo.Coordinate;

import java.util.List;

/** Finds the way between two points. */
public interface RoutingProvider {

	Leg route(Coordinate from, Coordinate to, BikeProfile profile);

	record Leg(List<Coordinate> coordinates, double ascentMeters) {
	}
}
