package de.wegelust.web;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.wegelust.user.SignedInUser;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * For everything that keeps the server or the database busy for a moment, but does not need BRouter, see {@link RouteLimit}. Only
 * some of it runs at the same time for each user, the rest waits. Many people share the account to try Wegelust, so there each
 * session counts on its own, and all of them together only get as much as a single user. That leaves enough for everybody else.
 */
@Component
class WorkLimit {

	static final int MAX_RUNNING = 2;
	/** Running and waiting ones, more than a page ever asks for at the same time. */
	static final int MAX_OPEN = 8;
	/** The same for the shared account. Each occupies a thread of the server and the memory for its request. */
	static final int MAX_DEMO_OPEN = 16;

	private static final String BUSY = "Es laufen noch andere Anfragen von dir. Versuche es gleich noch einmal.";
	private static final String DEMO_BUSY = "Im Testkonto ist gerade viel los. Versuche es gleich noch einmal.";

	/** Forgotten when nothing uses them any longer. */
	private final Cache<String, Places> places = Caffeine.newBuilder().weakValues().build();
	private final Places demo;
	private final Duration patience;

	WorkLimit() {
		this(Duration.ofSeconds(10));
	}

	WorkLimit(Duration patience) {
		this.patience = patience;
		this.demo = new Places(MAX_DEMO_OPEN, DEMO_BUSY);
	}

	/**
	 * @param session only matters for the shared account
	 * @throws TooBusyException if the others take too long
	 */
	<T> T run(SignedInUser user, String session, Supplier<T> work) {
		Places own = places.get(user.isDemo() ? "session " + session : "user " + user.id(), _ -> new Places(MAX_OPEN, BUSY));
		return own.run(patience, user.isDemo() ? () -> demo.run(patience, work) : work);
	}

	private static final class Places {

		private final Semaphore open;
		/** Those who wait get them in the order of their arrival. */
		private final Semaphore running = new Semaphore(MAX_RUNNING, true);
		private final String busy;

		private Places(int maxOpen, String busy) {
			this.open = new Semaphore(maxOpen);
			this.busy = busy;
		}

		private <T> T run(Duration patience, Supplier<T> work) {
			if (!open.tryAcquire()) {
				throw new TooBusyException(busy);
			}
			try {
				if (!running.tryAcquire(patience.toMillis(), TimeUnit.MILLISECONDS)) {
					throw new TooBusyException(busy);
				}
				try {
					return work.get();
				} finally {
					running.release();
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new TooBusyException(busy);
			} finally {
				open.release();
			}
		}
	}
}
