package de.wegelust.gpx;

public class GpxException extends RuntimeException {

	GpxException(String message) {
		super(message);
	}

	GpxException(String message, Throwable cause) {
		super(message, cause);
	}
}
