package de.wegelust.share;

import java.time.Instant;

/**
 * An entry in the list of everything a user shares.
 *
 * @param path of the public link
 */
public record SharedTour(Share.Target target, String path, String name, double distanceMeters, boolean showPictures, Instant createdAt) {
}
