package de.wegelust.search;

import java.time.Duration;
import java.util.concurrent.CancellationException;

/** A search that waits or is running. */
public final class Search {

	private final boolean demo;
	private final Duration expected;
	/** Since when it waits, or is running. */
	private volatile long since = System.nanoTime();
	private volatile boolean stopped;
	private volatile boolean displaced;
	private volatile Progress progress = new Progress(SearchStep.WAITING, 0);

	Search(boolean demo, Duration expected) {
		this.demo = demo;
		this.expected = expected;
	}

	void start() {
		since = System.nanoTime();
	}

	Duration expected() {
		return expected;
	}

	Duration elapsed() {
		return Duration.ofNanos(System.nanoTime() - since);
	}

	/** Of a search that is running. It may take longer than expected. */
	Duration remaining() {
		Duration left = expected.minus(elapsed());
		return left.isNegative() || stopped ? Duration.ZERO : left;
	}

	boolean isDemo() {
		return demo;
	}

	void stop() {
		stopped = true;
	}

	/** Stops it although somebody is still waiting for the result. */
	void displace() {
		displaced = true;
		stopped = true;
	}

	boolean isDisplaced() {
		return displaced;
	}

	/** Nobody is interested in the result any longer, or others go first. */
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
