package de.wegelust.picture;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * A picture of a tour or a recording, without its content.
 *
 * @param lon     null if the camera did not know where it was, likewise the latitude
 * @param takenAt null if that is not known
 */
public record Picture(long id, int width, int height, @Nullable String title, @Nullable Double lon, @Nullable Double lat,
					  @Nullable Instant takenAt) {
}
