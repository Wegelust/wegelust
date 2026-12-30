package de.wegelust.surface;

import de.wegelust.routing.SurfaceSection;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** @param surfaces null if they still have to be found, empty if that is not possible */
public record Surfaces(@Nullable List<SurfaceSection> surfaces) {
}
