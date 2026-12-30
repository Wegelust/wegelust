package de.wegelust.web;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.wegelust.routing.RoutingException;
import de.wegelust.user.SignedInUser;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Only some calculations at the same time for each user, so that nobody occupies BRouter. */
@Component
class RouteLimit {

	private static final int MAX_CALCULATIONS = 2;
	private static final int MAX_WAITING = 8;
	private static final Duration CALCULATION_WAIT = Duration.ofSeconds(20);

	/** Forgotten when nothing uses them any longer. */
	private final Cache<Long, Semaphore> calculations = Caffeine.newBuilder().weakValues().build();

	/** @throws RoutingException if the others take too long */
	<T> T calculate(SignedInUser user, Supplier<T> calculation) {
		Semaphore running = calculations.get(user.id(), _ -> new Semaphore(MAX_CALCULATIONS, true));
		try {
			// those who wait occupy a thread of the server
			if (running.getQueueLength() >= MAX_WAITING || !running.tryAcquire(CALCULATION_WAIT.toSeconds(), TimeUnit.SECONDS)) {
				throw RoutingException.unavailable("Es laufen noch andere Berechnungen von dir. Versuche es gleich noch einmal.", null);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw RoutingException.unavailable("Die Berechnung wurde abgebrochen.", e);
		}
		try {
			return calculation.get();
		} finally {
			running.release();
		}
	}
}
