package de.wegelust.highlight;

import org.jspecify.annotations.Nullable;

/**
 * A shared highlight that an admin should check.
 *
 * @param creator null if the account has been deleted
 */
public record ReportedHighlight(OwnHighlight highlight, @Nullable String creator) {
}
