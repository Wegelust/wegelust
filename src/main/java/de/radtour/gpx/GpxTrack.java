package de.radtour.gpx;

import de.radtour.geo.Coordinate;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

public record GpxTrack(@Nullable String name, @Nullable Instant startedAt, List<Coordinate> coordinates) {
}
