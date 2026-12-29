package de.wegelust.routing;

/** The message is shown to the user. */
public class RoutingException extends RuntimeException {

	private final boolean serviceUnavailable;

	private RoutingException(String message, boolean serviceUnavailable, Throwable cause) {
		super(message, cause);
		this.serviceUnavailable = serviceUnavailable;
	}

	public static RoutingException noRoute(String message) {
		return new RoutingException(message, false, null);
	}

	public static RoutingException unavailable(String message, Throwable cause) {
		return new RoutingException(message, true, cause);
	}

	public boolean isServiceUnavailable() {
		return serviceUnavailable;
	}
}
