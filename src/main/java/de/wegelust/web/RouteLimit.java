package de.wegelust.web;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.wegelust.routing.RoutingException;
import de.wegelust.user.SignedInUser;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Only some calculations at the same time for each user, so that nobody occupies BRouter. Many people share the account to try
 * Wegelust, so there each session counts on its own, and all of them together have a limit as well.
 */
@Component
class RouteLimit {

	private static final int MAX_CALCULATIONS = 2;
	private static final int MAX_WAITING = 8;
	/** Running and waiting ones of the shared account. Each occupies a thread of the server, which has 200. */
	static final int MAX_DEMO = 30;

	/** Forgotten when nothing uses them any longer. */
	private final Cache<String, Places> places = Caffeine.newBuilder().weakValues().build();

	/**
	 * Completed when nobody is interested in the calculation any longer. That may arrive before the calculation itself.
	 * They are kept longer than any calculation takes.
	 */
	private final Cache<Key, CompletableFuture<Void>> stops = Caffeine.newBuilder()
		.expireAfterWrite(Duration.ofMinutes(10)).maximumSize(10_000).build();

	private final Semaphore demo = new Semaphore(MAX_DEMO);
	private final Duration patience;

	RouteLimit() {
		this(Duration.ofSeconds(20));
	}

	RouteLimit(Duration patience) {
		this.patience = patience;
	}

	/** @throws RoutingException if the others take too long */
	<T> T calculate(SignedInUser user, String session, Supplier<T> calculation) {
		return calculate(user, session, null, _ -> calculation.get());
	}

	/**
	 * @param session     only matters for the shared account
	 * @param id          to {@link #stop} it, chosen by the browser. Null if that is not possible.
	 * @param calculation receives what is completed when it should stop
	 * @throws RoutingException      if the others take too long
	 * @throws CancellationException if it has been stopped
	 */
	<T> T calculate(SignedInUser user, String session, @Nullable String id, Function<CompletableFuture<Void>, T> calculation) {
		if (!user.isDemo()) {
			return calculate(planner(user, session), id, calculation);
		}
		if (!demo.tryAcquire()) {
			throw RoutingException.unavailable("Im Testkonto planen gerade viele gleichzeitig. Versuche es gleich noch einmal.", null);
		}
		try {
			return calculate(planner(user, session), id, calculation);
		} finally {
			demo.release();
		}
	}

	private <T> T calculate(String planner, @Nullable String id, Function<CompletableFuture<Void>, T> calculation) {
		Key key = id == null ? null : new Key(planner, id);
		CompletableFuture<Void> stopped = key == null ? new CompletableFuture<>() : stops.get(key, _ -> new CompletableFuture<>());
		Places own = places.get(planner, _ -> new Places());
		try {
			own.take(stopped, patience);
			try {
				return calculation.apply(stopped);
			} finally {
				own.release();
			}
		} finally {
			if (key != null) {
				stops.invalidate(key);
			}
		}
	}

	/** Makes room for others at once, also if the calculation is still waiting. */
	void stop(SignedInUser user, String session, String id) {
		stops.get(new Key(planner(user, session), id), _ -> new CompletableFuture<>()).complete(null);
	}

	private static String planner(SignedInUser user, String session) {
		return user.isDemo() ? "session " + session : "user " + user.id();
	}

	private record Key(String planner, String id) {
	}

	/** Of a single user. Those who wait get them in the order of their arrival. */
	private static final class Places {

		private final Queue<CompletableFuture<Void>> waiting = new ArrayDeque<>();
		private int taken;

		void take(CompletableFuture<Void> stopped, Duration patience) {
			CompletableFuture<Void> turn = enqueue();
			try {
				CompletableFuture.anyOf(turn, stopped).get(patience.toMillis(), TimeUnit.MILLISECONDS);
				if (stopped.isDone()) {
					giveUp(turn);
					throw new CancellationException("The calculation has been stopped");
				}
			} catch (TimeoutException e) {
				giveUp(turn);
				throw busy();
			} catch (InterruptedException e) {
				giveUp(turn);
				Thread.currentThread().interrupt();
				throw RoutingException.unavailable("Die Berechnung wurde abgebrochen.", e);
			} catch (ExecutionException e) {
				// neither of them ever fails
				giveUp(turn);
				throw new IllegalStateException(e);
			}
		}

		private synchronized CompletableFuture<Void> enqueue() {
			if (taken < MAX_CALCULATIONS) {
				taken++;
				return CompletableFuture.completedFuture(null);
			}
			// those who wait occupy a thread of the server
			if (waiting.size() >= MAX_WAITING) {
				throw busy();
			}
			CompletableFuture<Void> turn = new CompletableFuture<>();
			waiting.add(turn);
			return turn;
		}

		private synchronized void giveUp(CompletableFuture<Void> turn) {
			// it may have got its place in the meantime
			if (!waiting.remove(turn)) {
				release();
			}
		}

		synchronized void release() {
			CompletableFuture<Void> next = waiting.poll();
			if (next == null) {
				taken--;
			} else {
				next.complete(null);
			}
		}

		private static RoutingException busy() {
			return RoutingException.unavailable("Es laufen noch andere Berechnungen von dir. Versuche es gleich noch einmal.", null);
		}
	}
}
