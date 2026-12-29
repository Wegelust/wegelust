package de.wegelust.search;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Timeout(20)
class SearchQueueTest {

	private final SearchQueue queue = new SearchQueue();
	private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
	private final CountDownLatch finish = new CountDownLatch(1);
	private final List<String> order = new CopyOnWriteArrayList<>();

	@AfterEach
	void tearDown() {
		finish.countDown();
		threads.close();
	}

	@Test
	void runsOneAfterTheOtherAndTheDemoLast() throws Exception {
		CompletableFuture<String> first = start("a", false);
		CompletableFuture<String> demo = start("demo", true);
		CompletableFuture<String> second = start("b", false);
		CompletableFuture<String> third = start("c", false);
		assertThat(queue.progress("b").step()).isEqualTo(SearchStep.WAITING);
		assertThat(order).containsExactly("a");

		finish.countDown();

		CompletableFuture.allOf(first, second, third, demo).get();
		assertThat(order).containsExactly("a", "b", "c", "demo");
		assertThat(queue.progress("a")).isNull();
	}

	@Test
	void theQueueIsLimited() throws Exception {
		start("a", false);
		start("demo", true);
		assertThatThrownBy(() -> queue.run("other demo", true, _ -> "")).isInstanceOf(SearchQueueFullException.class);
		start("b", false);
		start("c", false);
		assertThatThrownBy(() -> queue.run("d", false, _ -> "")).isInstanceOf(SearchQueueFullException.class);
	}

	@Test
	void aNewSearchReplacesTheOneOfTheSameSession() throws Exception {
		CompletableFuture<String> running = start("a", false);
		CompletableFuture<String> waiting = start("b", false);
		CompletableFuture<String> next = start("b", false);
		assertThatThrownBy(waiting::join).hasCauseInstanceOf(CancellationException.class);

		CompletableFuture<String> replacing = start("a", false);
		assertThatThrownBy(running::join).hasCauseInstanceOf(CancellationException.class);
		finish.countDown();
		assertThat(next.get()).isEqualTo("b");
		assertThat(replacing.get()).isEqualTo("a");
	}

	@Test
	void onlyTheSameSessionStopsASearch() throws Exception {
		CompletableFuture<String> search = start("a", false);
		queue.stop("b");
		assertThat(queue.progress("a")).isNotNull();
		assertThat(queue.progress("b")).isNull();
		queue.stop("a");
		assertThatThrownBy(search::join).hasCauseInstanceOf(CancellationException.class);
		assertThat(queue.<String>run("b", false, _ -> "next")).isEqualTo("next");
	}

	@Test
	void continuesAfterAFailure() {
		assertThatThrownBy(() -> queue.run("a", false, _ -> {
			throw new IllegalStateException("broken");
		})).hasMessage("broken");
		assertThat(queue.<String>run("a", false, _ -> "next")).isEqualTo("next");
	}

	/** Returns when the search is known. It runs until {@link #finish}, or until it is stopped. */
	private CompletableFuture<String> start(String session, boolean demo) throws InterruptedException {
		Search.Progress before = queue.progress(session);
		CompletableFuture<String> result = CompletableFuture.supplyAsync(() -> queue.run(session, demo, search -> {
			search.report(SearchStep.WAYS, 0);
			order.add(session);
			while (finish.getCount() > 0 && !search.isStopped()) {
				Thread.onSpinWait();
			}
			return session;
		}), threads);
		while (queue.progress(session) == null || queue.progress(session) == before) {
			Thread.sleep(5);
		}
		// the first one starts at once
		Thread.sleep(20);
		return result;
	}
}
