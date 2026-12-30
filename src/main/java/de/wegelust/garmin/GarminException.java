package de.wegelust.garmin;

/** The message is shown to the user. */
public class GarminException extends RuntimeException {

	private final Reason reason;

	GarminException(String message, Reason reason) {
		super(message);
		this.reason = reason;
	}

	Reason reason() {
		return reason;
	}

	enum Reason {
		/** The user needs a new API key. */
		KEY_REJECTED,
		/** Garmin does not accept more requests for some time. */
		LIMITED,
		/** There is no point in asking for anything else now. */
		UNAVAILABLE,
		/** Something may be wrong with this request only. */
		FAILED
	}
}
