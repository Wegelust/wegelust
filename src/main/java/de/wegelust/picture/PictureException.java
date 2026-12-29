package de.wegelust.picture;

/** The file is not a picture that can be read. */
public class PictureException extends RuntimeException {

	PictureException(String message) {
		super(message);
	}

	PictureException(String message, Throwable cause) {
		super(message, cause);
	}
}
