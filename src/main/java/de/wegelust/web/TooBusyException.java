package de.wegelust.web;

/** There is too much to do at the moment, later it works again. The message is shown to the user. */
class TooBusyException extends RuntimeException {

	TooBusyException(String message) {
		super(message);
	}
}
