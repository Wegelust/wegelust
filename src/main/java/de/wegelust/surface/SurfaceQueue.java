package de.wegelust.surface;

import de.wegelust.geo.Coordinate;
import de.wegelust.recording.RecordingsChanged;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.surface.SurfaceRepository.PendingLine;
import de.wegelust.tour.ToursChanged;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Finds the surfaces of imported tours and rides in the background, one line after the other. Somebody may import a
 * thousand of them, so everything else goes first. What is left is in the database, so a restart continues.
 */
@Component
public class SurfaceQueue {

	private static final Logger LOG = LoggerFactory.getLogger(SurfaceQueue.class);
	/** BRouter may start at the same time, or be updated. */
	private static final Duration RETRY_DELAY = Duration.ofSeconds(30);
	/** One less than BRouter may do at the same time. */
	private static final int HURRIED_PARALLELISM = 3;

	private final SurfaceRepository repository;
	private final SurfaceFinder finder;
	private final boolean enabled;
	private final Set<Key> preferred = new LinkedHashSet<>();
	private final Semaphore changed = new Semaphore(0);
	private volatile boolean hurried;
	private long lastUser;
	private @Nullable Thread worker;

	SurfaceQueue(SurfaceRepository repository, SurfaceFinder finder,
				 @Value("${wegelust.surfaces.in-background:true}") boolean enabled) {
		this.repository = repository;
		this.finder = finder;
		this.enabled = enabled;
	}

	@EventListener(ApplicationReadyEvent.class)
	void start() {
		if (enabled) {
			worker = Thread.ofVirtual().name("surfaces").start(this::work);
		}
	}

	@PreDestroy
	void stop() {
		if (worker != null) {
			worker.interrupt();
		}
	}

	/** After the transaction, because the line could not be found before. */
	@TransactionalEventListener(fallbackExecution = true)
	void toursChanged(ToursChanged event) {
		changed.release();
	}

	@TransactionalEventListener(fallbackExecution = true)
	void recordingsChanged(RecordingsChanged event) {
		changed.release();
	}

	/** Those of a tour that somebody is looking at. If they still have to be found, it is the next one. Empty without such a tour. */
	public Optional<Surfaces> ofTour(long userId, long id) {
		return find(userId, new Key(true, id));
	}

	/** The same for a ride. */
	public Optional<Surfaces> ofRecording(long userId, long id) {
		return find(userId, new Key(false, id));
	}

	private Optional<Surfaces> find(long userId, Key key) {
		Optional<Surfaces> surfaces = repository.findSurfaces(userId, key);
		if (enabled && surfaces.isPresent() && surfaces.get().surfaces() == null) {
			synchronized (preferred) {
				preferred.add(key);
			}
			changed.release();
		}
		return surfaces;
	}

	/** Uses BRouter as much as possible until nothing is left. Those who are planning still go first. */
	public void hurry() {
		hurried = true;
		changed.release();
	}

	private void work() {
		try {
			while (true) {
				try {
					findAll();
					changed.acquire();
				} catch (RoutingException e) {
					LOG.warn("BRouter does not answer, the surfaces have to wait");
					changed.tryAcquire(RETRY_DELAY.toSeconds(), TimeUnit.SECONDS);
				} catch (RuntimeException e) {
					LOG.error("Could not find surfaces", e);
					Thread.sleep(RETRY_DELAY);
				}
				changed.drainPermits();
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** @throws RoutingException if BRouter does not answer */
	void findAll() throws InterruptedException {
		long begin = System.nanoTime();
		int lines = 0;
		for (Optional<PendingLine> next = next(); next.isPresent(); next = next()) {
			find(next.get());
			lines++;
		}
		hurried = false;
		if (lines > 0) {
			LOG.info("Found the surfaces of {} lines in {} s", lines, Duration.ofNanos(System.nanoTime() - begin).toSeconds());
		}
	}

	private Optional<PendingLine> next() {
		while (true) {
			Key key;
			synchronized (preferred) {
				if (preferred.isEmpty()) {
					break;
				}
				key = preferred.iterator().next();
				preferred.remove(key);
			}
			Optional<PendingLine> line = repository.find(key);
			if (line.isPresent()) {
				return line;
			}
		}
		Optional<PendingLine> line = repository.findNext(lastUser);
		line.ifPresent(found -> lastUser = found.userId());
		return line;
	}

	private void find(PendingLine line) throws InterruptedException {
		List<Coordinate> coordinates = repository.findCoordinates(line).orElse(null);
		if (coordinates == null) {
			return;
		}
		List<SurfaceSection> surfaces;
		try {
			surfaces = finder.find(coordinates, BikeProfile.toFollow(line.bike()), hurried ? HURRIED_PARALLELISM : 1);
		} catch (RoutingException e) {
			throw e;
		} catch (RuntimeException e) {
			// otherwise it would be the next one again, and all others would wait forever
			LOG.error("Could not find the surfaces of {} {}", line.tour() ? "tour" : "ride", line.id(), e);
			surfaces = List.of();
		}
		repository.save(line, surfaces);
	}

	/** @param tour whether it is a tour or a ride */
	record Key(boolean tour, long id) {
	}
}
