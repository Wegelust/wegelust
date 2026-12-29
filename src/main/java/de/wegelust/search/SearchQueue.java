package de.wegelust.search;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * Large searches keep the whole server busy, so only one is running at a time. Each session has at most one, a new search
 * replaces the previous one. Sessions instead of users, because many people share the account to try Wegelust.
 */
@Component
public class SearchQueue {

	/** Browsers give up after five minutes, and a search may take more than one. */
	static final int MAX_WAITING = 3;

	private final ReentrantLock lock = new ReentrantLock();
	private final Condition changed = lock.newCondition();
	private final Map<String, Search> bySession = new HashMap<>();
	private final List<Search> waiting = new ArrayList<>();
	private @Nullable Search running;

	/**
	 * Waits until it is the turn of this search.
	 *
	 * @param demo for the shared account, which has only one place in the queue. Everybody else goes first.
	 * @throws CancellationException    if the search has been stopped
	 * @throws SearchQueueFullException if too many others are waiting
	 */
	public <T> T run(String session, boolean demo, Function<Search, T> work) {
		Search search = new Search(demo);
		lock.lock();
		try {
			enqueue(session, search);
			try {
				while (!search.isStopped() && (running != null || waiting.getFirst() != search)) {
					changed.await();
				}
				search.checkStopped();
				running = search;
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new CancellationException("Interrupted");
			} finally {
				waiting.remove(search);
				if (running != search) {
					leave(session, search);
				}
			}
		} finally {
			lock.unlock();
		}
		try {
			T result = work.apply(search);
			search.checkStopped();
			return result;
		} finally {
			lock.lock();
			try {
				running = null;
				leave(session, search);
			} finally {
				lock.unlock();
			}
		}
	}

	private void enqueue(String session, Search search) {
		stop(bySession.get(session));
		if (running != null || !waiting.isEmpty()) {
			if (waiting.size() >= MAX_WAITING || search.isDemo() && waiting.stream().anyMatch(Search::isDemo)) {
				throw new SearchQueueFullException();
			}
		}
		bySession.put(session, search);
		int position = waiting.size();
		while (!search.isDemo() && position > 0 && waiting.get(position - 1).isDemo()) {
			position--;
		}
		waiting.add(position, search);
	}

	private void leave(String session, Search search) {
		bySession.remove(session, search);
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

	/** Ends the search of the session, which then throws a {@link CancellationException}. */
	public void stop(String session) {
		lock.lock();
		try {
			stop(bySession.get(session));
		} finally {
			lock.unlock();
		}
	}

	/** Of the search of the session, or null if there is none. */
	public Search.@Nullable Progress progress(String session) {
		lock.lock();
		try {
			Search search = bySession.get(session);
			return search == null ? null : search.progress();
		} finally {
			lock.unlock();
		}
	}
}
