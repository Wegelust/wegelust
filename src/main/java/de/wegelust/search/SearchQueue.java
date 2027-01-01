package de.wegelust.search;

import de.wegelust.usage.Usage;
import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * Large searches keep the whole server busy, so only one is running at a time. Everybody has at most one, a new search
 * replaces the previous one. The caller decides who that is, because many people share the account to try Wegelust. Its
 * searches end as soon as somebody else wants to search.
 */
@Component
public class SearchQueue {

	/**
	 * Browsers give up after five minutes, and a search may take almost two and a half. The shared account does not count,
	 * so that it never takes the place of others.
	 */
	static final int MAX_WAITING = 1;

	private final ReentrantLock lock = new ReentrantLock();
	private final Condition changed = lock.newCondition();
	private final Map<String, Search> bySearcher = new HashMap<>();
	private final List<Search> waiting = new ArrayList<>();
	private @Nullable Search running;
	private final MeterRegistry metrics;

	SearchQueue(MeterRegistry metrics) {
		this.metrics = metrics;
	}

	/**
	 * Waits until it is the turn of this search.
	 *
	 * @param demo     for the shared account, which has only one place in the queue. Everybody else goes first, also if its
	 *                 search is already running.
	 * @param expected how long it will probably take, to tell those who wait
	 * @throws CancellationException    if the search has been stopped
	 * @throws SearchDisplacedException if it was one of the shared account and had to make room
	 * @throws SearchQueueFullException if too many others are waiting
	 */
	public <T> T run(String searcher, boolean demo, Duration expected, Function<Search, T> work) {
		Search search = new Search(demo, expected);
		lock.lock();
		try {
			enqueue(searcher, search);
			try {
				while (!search.isStopped() && (running != null || waiting.getFirst() != search)) {
					changed.await();
				}
				search.checkStopped();
				metrics.timer("wegelust.search.waiting").record(search.elapsed());
				running = search;
				search.start();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new CancellationException("Interrupted");
			} finally {
				waiting.remove(search);
				if (running != search) {
					leave(searcher, search);
				}
			}
		} finally {
			lock.unlock();
		}
		String outcome = "failed";
		try {
			T result = work.apply(search);
			search.checkStopped();
			outcome = "finished";
			return result;
		} catch (CancellationException e) {
			if (search.isDisplaced()) {
				outcome = "displaced";
				throw new SearchDisplacedException();
			}
			outcome = "stopped";
			throw e;
		} finally {
			metrics.timer("wegelust.search.duration", "outcome", outcome, "who", Usage.who(demo)).record(search.elapsed());
			lock.lock();
			try {
				running = null;
				leave(searcher, search);
			} finally {
				lock.unlock();
			}
		}
	}

	private void enqueue(String searcher, Search search) {
		stop(bySearcher.get(searcher));
		if (!search.isDemo() && running != null && running.isDemo() && !running.isStopped()) {
			running.displace();
		}
		if (running != null || !waiting.isEmpty()) {
			long others = waiting.stream().filter(other -> !other.isDemo()).count();
			// one that has been stopped ends soon, so there is room for its replacement
			if (running != null && !running.isStopped()) {
				others++;
			}
			if (others > MAX_WAITING || search.isDemo() && waiting.stream().anyMatch(Search::isDemo)) {
				metrics.counter("wegelust.search.rejected", "who", Usage.who(search.isDemo())).increment();
				throw new SearchQueueFullException();
			}
		}
		bySearcher.put(searcher, search);
		int position = waiting.size();
		while (!search.isDemo() && position > 0 && waiting.get(position - 1).isDemo()) {
			position--;
		}
		waiting.add(position, search);
	}

	private void leave(String searcher, Search search) {
		bySearcher.remove(searcher, search);
		changed.signalAll();
	}

	private void stop(@Nullable Search search) {
		if (search != null) {
			search.stop();
			// makes room at once, its thread notices later
			waiting.remove(search);
			changed.signalAll();
		}
	}

	/** Ends the search of this searcher, which then throws a {@link CancellationException}. */
	public void stop(String searcher) {
		lock.lock();
		try {
			stop(bySearcher.get(searcher));
		} finally {
			lock.unlock();
		}
	}

	/** Of the search of this searcher, or null if there is none. */
	public @Nullable Status status(String searcher) {
		lock.lock();
		try {
			Search search = bySearcher.get(searcher);
			if (search == null) {
				return null;
			}
			int position = waiting.indexOf(search);
			if (position == -1) {
				return new Status(search.progress(), 0, search.remaining(), search.elapsed());
			}
			List<Search> before = waiting.subList(0, position);
			Duration remaining = before.stream().map(Search::expected).reduce(Duration.ZERO, Duration::plus);
			// one that has been stopped ends soon, mostly it is the previous one of the same searcher
			boolean busy = running != null && !running.isStopped();
			return new Status(search.progress(), busy ? position + 1 : position,
				busy ? remaining.plus(running.remaining()) : remaining, search.elapsed());
		} finally {
			lock.unlock();
		}
	}

	/**
	 * @param ahead     how many searches come first, 0 if it is running
	 * @param remaining estimated, until it begins or, if it is running, until it ends
	 * @param elapsed   since it waits or, if it is running, since it has begun
	 */
	public record Status(Search.Progress progress, int ahead, Duration remaining, Duration elapsed) {
	}
}
