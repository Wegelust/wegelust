package de.wegelust.track;

import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** @param times one for each coordinate, null where the file has none */
public record Track(@Nullable String name, List<Coordinate> coordinates, List<@Nullable Instant> times) {

	public @Nullable Instant startedAt() {
		return times.stream().filter(Objects::nonNull).findFirst().orElse(null);
	}
}
