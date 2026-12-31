package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;

import java.util.List;

/** Finds the way between two points. */
public interface RoutingProvider {

	Leg route(Coordinate from, Coordinate to, BikeProfile profile);

	/** @param surfaces of the whole leg, or empty if they are not known */
	record Leg(List<Coordinate> coordinates, double ascentMeters, List<SurfaceSection> surfaces) {

		public Leg(List<Coordinate> coordinates, double ascentMeters) {
			this(coordinates, ascentMeters, List.of());
		}

		/** The surfaces as a part of a route on which this leg begins at the distance. Those that are not known are a section, too. */
		public List<SurfaceSection> surfacesFrom(double startMeters) {
			if (surfaces.isEmpty()) {
				return List.of(new SurfaceSection(Surface.UNKNOWN, startMeters, startMeters + Geo.length(coordinates)));
			}
			return surfaces.stream()
				.map(section -> section.at(startMeters + section.fromMeters(), startMeters + section.toMeters())).toList();
		}
	}
}
