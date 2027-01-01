package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;

import java.util.ArrayList;
import java.util.List;

/**
 * A part of a route that may lead somewhere else, while the rest stays as it is. It may also be the whole route.
 *
 * @param before        waypoints up to the beginning of the part. The last one is there, so it may be a new one.
 * @param places        waypoints on the part that have been chosen because of what is there, or where a trip stays overnight.
 *                      It still has to lead to them.
 * @param placeMeters   where they are, from the beginning of the part
 * @param after         waypoints from the end of the part. Empty if that is where a round trip returns to its start.
 * @param end           the end of the part
 * @param line          the part itself, the others are what stays
 * @param surfaces      of the part
 */
record Section(List<Waypoint> before, List<Waypoint> places, List<Double> placeMeters, List<Waypoint> after, Coordinate end,
			   List<Coordinate> lineBefore, List<Coordinate> line, List<Coordinate> lineAfter,
			   List<SurfaceSection> surfaces) {

	/** Closer to a waypoint than this the part begins or ends there, so that there are not two of them next to each other. */
	private static final double SAME_PLACE_METERS = 200;

	/** @param route through the waypoints */
	static Section of(List<Waypoint> waypoints, RouteMode mode, Route route, double fromMeters, double toMeters) {
		List<Coordinate> coordinates = route.coordinates();
		double[] distances = Geo.cumulativeDistances(coordinates);
		List<Double> stops = route.waypointDistances();
		int first = closest(stops, fromMeters);
		int last = closest(stops, toMeters);
		double from = first == -1 ? fromMeters : stops.get(first);
		double to = last == -1 ? toMeters : stops.get(last);
		int start = indexAt(distances, from);
		int end = indexAt(distances, to);
		if (start >= end) {
			throw new IllegalArgumentException("The section is empty");
		}

		List<Waypoint> before = new ArrayList<>();
		List<Waypoint> places = new ArrayList<>();
		List<Double> placeMeters = new ArrayList<>();
		List<Waypoint> after = new ArrayList<>();
		for (int i = 0; i < waypoints.size(); i++) {
			Waypoint waypoint = waypoints.get(i);
			double meters = stops.get(i);
			if (i == first || i != last && meters <= from) {
				before.add(waypoint);
			} else if (i == last || meters >= to) {
				after.add(waypoint);
			} else if (waypoint.label() != null || waypoint.poiId() != null || waypoint.nights() > 0) {
				places.add(waypoint);
				placeMeters.add(meters - from);
			}
		}
		if (first == -1) {
			before.add(at(coordinates.get(start)));
		}
		boolean returns = mode == RouteMode.ROUND_TRIP && last == waypoints.size();
		if (last == -1) {
			after.addFirst(at(coordinates.get(end)));
		}
		return new Section(before, places, placeMeters, after, (returns ? waypoints : after).getFirst().toCoordinate(),
			coordinates.subList(0, start + 1), coordinates.subList(start, end + 1), coordinates.subList(end, coordinates.size()),
			SurfaceSection.cut(route.surfaces(), distances[start], distances[end]));
	}

	Coordinate start() {
		return before.getLast().toCoordinate();
	}

	/** Whether it leads back to where it begins, and there is nothing in between that tells the way. */
	boolean isLoop() {
		return places.isEmpty() && start().equals(end);
	}

	/** The whole route, if this part is replaced. */
	List<Coordinate> lineWith(List<Coordinate> other) {
		List<Coordinate> result = new ArrayList<>(lineBefore);
		result.addAll(other);
		result.addAll(lineAfter);
		return result;
	}

	/** Those of the whole route, if these are on this part. */
	List<Waypoint> waypointsWith(List<Waypoint> between) {
		List<Waypoint> result = new ArrayList<>(before);
		result.addAll(between);
		result.addAll(after);
		return result;
	}

	private static Waypoint at(Coordinate place) {
		return new Waypoint(place.lon(), place.lat(), null, null);
	}

	/** Index of the waypoint at this distance, or -1. */
	private static int closest(List<Double> stops, double meters) {
		int best = -1;
		double nearest = SAME_PLACE_METERS;
		for (int i = 0; i < stops.size(); i++) {
			double away = Math.abs(stops.get(i) - meters);
			if (away <= nearest) {
				best = i;
				nearest = away;
			}
		}
		return best;
	}

	private static int indexAt(double[] distances, double meters) {
		int best = 0;
		for (int i = 1; i < distances.length; i++) {
			if (Math.abs(distances[i] - meters) < Math.abs(distances[best] - meters)) {
				best = i;
			}
		}
		return best;
	}
}
