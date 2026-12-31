package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.RoutingProvider.Leg;

import java.util.ArrayList;
import java.util.List;

/** Corrects routes through arbitrary points. */
public final class DeadEnds {

	private DeadEnds() {
	}

	/**
	 * The route often leaves its way just to reach one of the points between the legs and then turns around.
	 * Such a point is moved back to where the route turns off.
	 */
	public static List<Leg> remove(List<Leg> legs) {
		List<Leg> result = new ArrayList<>(legs);
		for (int i = 1; i < result.size(); i++) {
			List<Coordinate> before = result.get(i - 1).coordinates();
			List<Coordinate> after = result.get(i).coordinates();
			int common = 0;
			while (common < Math.min(before.size(), after.size())
				&& isSamePlace(before.get(before.size() - 1 - common), after.get(common))) {
				common++;
			}
			if (common > 1) {
				result.set(i - 1, shorten(result.get(i - 1), 0, before.size() - common + 1));
				result.set(i, shorten(result.get(i), common - 1, after.size()));
			}
		}
		return result;
	}

	/** Without a detour there may be nothing left before a point, then the point is not needed and its leg is left out. */
	public static List<Leg> removeWithEmptyLegs(List<Leg> legs) {
		List<Leg> result = remove(legs);
		while (result.size() > 1 && result.stream().anyMatch(leg -> leg.coordinates().size() < 2)) {
			result = remove(result.stream().filter(leg -> leg.coordinates().size() >= 2).toList());
		}
		return result;
	}

	private static boolean isSamePlace(Coordinate a, Coordinate b) {
		return a.lon() == b.lon() && a.lat() == b.lat();
	}

	/** The routing service filters elevations differently, so its ascent is reduced proportionally. */
	private static Leg shorten(Leg leg, int from, int to) {
		List<Coordinate> remaining = leg.coordinates().subList(from, to);
		double before = Geo.ascent(leg.coordinates());
		double ascent = before == 0 ? leg.ascentMeters() : leg.ascentMeters() * Geo.ascent(remaining) / before;
		double[] distances = Geo.cumulativeDistances(leg.coordinates());
		return new Leg(remaining, ascent, SurfaceSection.cut(leg.surfaces(), distances[from], distances[to - 1]));
	}
}
