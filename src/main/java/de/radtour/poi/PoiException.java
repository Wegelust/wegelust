package de.radtour.poi;

/** The message is shown to the user. */
public class PoiException extends RuntimeException {

	PoiException(String message, Throwable cause) {
		super(message, cause);
	}
}
