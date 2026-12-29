package de.wegelust.region;

import org.jspecify.annotations.Nullable;

/** The message is shown to the user. */
public class RegionException extends RuntimeException {

	RegionException(String message, @Nullable Throwable cause) {
		super(message, cause);
	}
}
