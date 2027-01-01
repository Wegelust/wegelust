package de.wegelust.search;

import java.util.concurrent.CancellationException;

/** A search of the shared account has been stopped, because somebody with an own account wants to search. */
public class SearchDisplacedException extends CancellationException {

	SearchDisplacedException() {
		super("The search made room for another one");
	}
}
