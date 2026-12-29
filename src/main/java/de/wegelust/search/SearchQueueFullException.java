package de.wegelust.search;

public class SearchQueueFullException extends RuntimeException {

	SearchQueueFullException() {
		super("Too many searches are waiting");
	}
}
