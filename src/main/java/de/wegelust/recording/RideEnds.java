package de.wegelust.recording;

import de.wegelust.geo.Coordinate;

import java.time.Instant;

/** Where a ride has started and where it has ended. */
public record RideEnds(Instant startedAt, Coordinate start, Coordinate end) {
}
