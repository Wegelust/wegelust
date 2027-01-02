package de.wegelust.weather;

/** The provider does not answer, or not with what was asked for. */
class WeatherException extends RuntimeException {

	private final boolean temporary;

	WeatherException(String message) {
		super(message);
		this.temporary = true;
	}

	/** @param temporary false if only this request was wrong, so that others can still succeed */
	WeatherException(Throwable cause, boolean temporary) {
		super(cause);
		this.temporary = temporary;
	}

	boolean isTemporary() {
		return temporary;
	}
}
