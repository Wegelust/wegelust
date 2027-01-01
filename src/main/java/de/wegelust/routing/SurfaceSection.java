package de.wegelust.routing;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A part of a route with the same surface and difficulty.
 *
 * @param trail      null if the way is no trail
 * @param fromMeters distance from the start of the route
 * @param toMeters   distance from the start of the route
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SurfaceSection(Surface surface, @Nullable Trail trail, double fromMeters, double toMeters) {

	public SurfaceSection(Surface surface, double fromMeters, double toMeters) {
		this(surface, null, fromMeters, toMeters);
	}

	public SurfaceSection at(double fromMeters, double toMeters) {
		return new SurfaceSection(surface, trail, fromMeters, toMeters);
	}

	/** The part between two distances, which are the start and the end of the result. */
	public static List<SurfaceSection> cut(List<SurfaceSection> sections, double fromMeters, double toMeters) {
		return join(sections.stream()
			.map(section -> section.at(Math.max(section.fromMeters, fromMeters) - fromMeters, Math.min(section.toMeters, toMeters) - fromMeters))
			.toList());
	}

	/** Joins neighbors that are the same, and leaves out those without a length. */
	public static List<SurfaceSection> join(List<SurfaceSection> sections) {
		List<SurfaceSection> result = new ArrayList<>();
		for (SurfaceSection section : sections) {
			if (section.toMeters <= section.fromMeters) {
				continue;
			}
			if (!result.isEmpty() && result.getLast().surface == section.surface && result.getLast().trail == section.trail) {
				result.add(section.at(result.removeLast().fromMeters, section.toMeters));
			} else {
				result.add(section);
			}
		}
		return result;
	}

	/** Where the surface is not known, it probably is paved. */
	public static double unpavedMeters(List<SurfaceSection> sections) {
		return sections.stream().filter(section -> section.surface() != Surface.UNKNOWN && !section.surface().isPaved())
			.mapToDouble(section -> section.toMeters() - section.fromMeters()).sum();
	}
}
