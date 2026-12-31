package de.wegelust.geocoding;

/** Places cannot be searched at the moment. */
public class GeocodingException extends RuntimeException {

	GeocodingException(Throwable cause) {
		super("Places cannot be searched", cause);
	}
}
