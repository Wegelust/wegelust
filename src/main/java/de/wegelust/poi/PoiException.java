package de.wegelust.poi;

import org.jspecify.annotations.Nullable;

/** The message is shown to the user. It consists of what has happened and what to do about it. */
public class PoiException extends RuntimeException {

	private final String problem;
	private final String advice;

	PoiException(String problem, String advice, @Nullable Throwable cause) {
		super(problem + " " + advice, cause);
		this.problem = problem;
		this.advice = advice;
	}

	public static PoiException tookTooLong() {
		return new PoiException("Die Suche hat zu lange gedauert.", "Versuche es noch einmal.", null);
	}

	public String problem() {
		return problem;
	}

	public String advice() {
		return advice;
	}
}
