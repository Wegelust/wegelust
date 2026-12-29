package de.wegelust.routing;

import java.util.ArrayList;
import java.util.List;

/**
 * A day of a trip on which the bike is ridden.
 *
 * @param number     position in the whole trip, days of rest are counted as well
 * @param fromMeters distance from the start of the route
 * @param toMeters   distance from the start of the route
 * @param waypoint   index of the waypoint where the day ends
 * @param nights     how long the trip stays there, 0 at the destination
 */
public record TripDay(int number, double fromMeters, double toMeters, double ascentMeters, int waypoint, int nights) {

	/** The days between the nights. Those at the start and at the destination are not part of the trip. */
	public static List<TripDay> of(List<Waypoint> waypoints, Route route) {
		List<TripDay> days = new ArrayList<>();
		int number = 1;
		double from = 0;
		double ascent = 0;
		for (int i = 1; i < waypoints.size(); i++) {
			ascent += route.legAscents().get(i - 1);
			boolean last = i == waypoints.size() - 1;
			int nights = last ? 0 : waypoints.get(i).nights();
			if (last || nights > 0) {
				double to = route.waypointDistances().get(i);
				days.add(new TripDay(number, from, to, ascent, i, nights));
				number += nights;
				from = to;
				ascent = 0;
			}
		}
		return days;
	}

	public double distanceMeters() {
		return toMeters - fromMeters;
	}

	public int restDays() {
		return Math.max(0, nights - 1);
	}
}
