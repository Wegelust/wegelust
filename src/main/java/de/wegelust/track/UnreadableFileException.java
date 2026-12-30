package de.wegelust.track;

/** A file of the user is damaged, or does not contain what is expected. */
public class UnreadableFileException extends RuntimeException {

	public UnreadableFileException(String message) {
		super(message);
	}

	public UnreadableFileException(String message, Throwable cause) {
		super(message, cause);
	}
}
