package de.wegelust.search;

import java.util.concurrent.CancellationException;

/** A search that waits or is running. */
public final class Search {

	private final boolean demo;
	private volatile boolean stopped;
	private volatile Progress progress = new Progress(SearchStep.WAITING, 0);

	Search(boolean demo) {
		this.demo = demo;
	}

	boolean isDemo() {
		return demo;
	}

	void stop() {
		stopped = true;
	}

	/** Nobody is interested in the result any longer. */
	public boolean isStopped() {
		return stopped;
	}

	public void checkStopped() {
		if (stopped) {
			throw new CancellationException("The search has been stopped");
		}
	}

	/** @param done finished part of the step from 0 to 1 */
	public void report(SearchStep step, double done) {
		progress = new Progress(step, done);
	}

	public Progress progress() {
		return progress;
	}

	/** @param done finished part of the step from 0 to 1 */
	public record Progress(SearchStep step, double done) {
	}
}
