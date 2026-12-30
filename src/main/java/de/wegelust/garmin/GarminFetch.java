package de.wegelust.garmin;

import de.wegelust.garmin.GarminProgress.State;
import de.wegelust.importing.ImportService.Outcome;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** One fetch of the rides of a user. It is changed by its own thread, while others look at the progress. */
class GarminFetch {

	/** Measured with a real account, until there are own measurements. */
	private static final double EXPECTED_SECONDS = 0.7;
	/** As many rides as the expectation counts, compared with the measurements. */
	private static final int EXPECTATION_WEIGHT = 3;

	private final CountDownLatch ended = new CountDownLatch(1);
	private volatile boolean stopRequested;
	private State state = State.COUNTING;
	private int total;
	private int done;
	private long loadingSince;
	private int imported;
	private int replaced;
	private int duplicates;
	private final List<String> failed = new ArrayList<>();
	private @Nullable String problem;
	private boolean keyRejected;

	synchronized GarminProgress progress() {
		Long secondsLeft = null;
		if (state == State.LOADING) {
			double measured = (System.nanoTime() - loadingSince) / 1e9;
			double each = (EXPECTED_SECONDS * EXPECTATION_WEIGHT + measured) / (EXPECTATION_WEIGHT + done);
			secondsLeft = Math.round(each * (total - done));
		}
		return new GarminProgress(state, total, done, secondsLeft, imported, replaced, duplicates, List.copyOf(failed), problem, keyRejected);
	}

	synchronized void counted(int newRides) {
		total = newRides;
		loadingSince = System.nanoTime();
		state = State.LOADING;
	}

	synchronized void finished(Outcome outcome) {
		done++;
		switch (outcome) {
			case NEW -> imported++;
			case REPLACED -> replaced++;
			case DUPLICATE -> duplicates++;
		}
	}

	synchronized void unreadable(String name) {
		done++;
		failed.add(name);
	}

	void done() {
		end(State.DONE);
	}

	void stopped() {
		end(State.STOPPED);
	}

	synchronized void fail(String message, boolean rejected) {
		problem = message;
		keyRejected = rejected;
		end(State.FAILED);
	}

	private synchronized void end(State last) {
		state = last;
		ended.countDown();
	}

	/** Takes effect after the current ride. */
	void stop() {
		stopRequested = true;
	}

	void checkStopped() {
		if (stopRequested) {
			throw new CancellationException("Stopped by the user");
		}
	}

	void await(Duration timeout) throws InterruptedException {
		ended.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
	}
}
