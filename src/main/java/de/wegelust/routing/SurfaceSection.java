package de.wegelust.routing;

import java.util.ArrayList;
import java.util.List;

/**
 * A part of a route with the same surface.
 *
 * @param fromMeters distance from the start of the route
 * @param toMeters   distance from the start of the route
 */
public record SurfaceSection(Surface surface, double fromMeters, double toMeters) {

	/** Joins neighbors with the same surface, and leaves out those without a length. */
	public static List<SurfaceSection> join(List<SurfaceSection> sections) {
		List<SurfaceSection> result = new ArrayList<>();
		for (SurfaceSection section : sections) {
			if (section.toMeters <= section.fromMeters) {
				continue;
			}
			if (!result.isEmpty() && result.getLast().surface == section.surface) {
				result.add(new SurfaceSection(section.surface, result.removeLast().fromMeters, section.toMeters));
			} else {
				result.add(section);
			}
		}
		return result;
	}
}
