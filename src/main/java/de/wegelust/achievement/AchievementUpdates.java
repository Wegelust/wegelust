package de.wegelust.achievement;

import de.wegelust.recording.RecordingsChanged;
import jakarta.annotation.PreDestroy;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Calculates the achievements in the background as soon as rides have changed, so that nobody has to wait for them. What
 * is outdated is known from the database, so a restart continues.
 */
@Component
class AchievementUpdates {

	private static final Logger LOG = LoggerFactory.getLogger(AchievementUpdates.class);
	/** Somebody may import a thousand rides, one after the other. They are calculated together when no more are coming. */
	private static final Duration QUIET = Duration.ofSeconds(2);

	private final AchievementService achievements;
	private final AchievementRepository repository;
	private final boolean enabled;
	private final Semaphore changed = new Semaphore(0);
	private @Nullable Thread worker;

	AchievementUpdates(AchievementService achievements, AchievementRepository repository,
					   @Value("${wegelust.achievements.in-background:true}") boolean enabled) {
		this.achievements = achievements;
		this.repository = repository;
		this.enabled = enabled;
	}

	@EventListener(ApplicationReadyEvent.class)
	void start() {
		if (enabled) {
			worker = Thread.ofVirtual().name("achievements").start(this::work);
		}
	}

	@PreDestroy
	void stop() {
		if (worker != null) {
			worker.interrupt();
		}
	}

	/** After the transaction, because the ride could not be found before. */
	@TransactionalEventListener(fallbackExecution = true)
	void on(RecordingsChanged event) {
		if (event.lines()) {
			changed.release();
		}
	}

	private void work() {
		try {
			while (true) {
				try {
					updateAll();
				} catch (RuntimeException e) {
					LOG.error("Could not find outdated achievements", e);
				}
				changed.acquire();
				do {
					changed.drainPermits();
				} while (changed.tryAcquire(QUIET.toMillis(), TimeUnit.MILLISECONDS));
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	void updateAll() {
		for (long userId : repository.findOutdated()) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}
			try {
				achievements.find(userId);
			} catch (RuntimeException e) {
				// the others should not have to wait for this one
				LOG.error("Could not calculate the achievements of user {}", userId, e);
			}
		}
	}
}
