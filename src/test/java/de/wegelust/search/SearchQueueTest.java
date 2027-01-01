package de.wegelust.search;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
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

	private static final Duration EXPECTED = Duration.ofSeconds(30);

	private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
	private final SearchQueue queue = new SearchQueue(metrics);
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
		assertThat(progress("b").step()).isEqualTo(SearchStep.WAITING);
		assertThat(order).containsExactly("a");

		finish.countDown();

		CompletableFuture.allOf(first, second, demo).get();
		assertThat(order).containsExactly("a", "b", "demo");
		assertThat(progress("a")).isNull();
	}

	@Test
	void theQueueIsLimited() throws Exception {
		start("a", false);
		start("demo", true);
		assertThatThrownBy(() -> queue.run("other demo", true, EXPECTED, _ -> "")).isInstanceOf(SearchQueueFullException.class);
		start("b", false);
		assertThatThrownBy(() -> queue.run("c", false, EXPECTED, _ -> "")).isInstanceOf(SearchQueueFullException.class);
	}

	@Test
	void aRunningDemoMakesRoomForOthers() throws Exception {
		CompletableFuture<String> demo = start("demo", true);
		start("a", false);
		assertThatThrownBy(demo::join).hasCauseInstanceOf(SearchDisplacedException.class);
		assertThat(order).containsExactly("demo", "a");
		// it does not take the place of somebody else
		CompletableFuture<String> second = start("b", false);

		finish.countDown();

		assertThat(second.get()).isEqualTo("b");
		assertThat(metrics.get("wegelust.search.duration").tag("outcome", "displaced").tag("who", "demo").timer().count()).isEqualTo(1);
	}

	@Test
	void aRunningDemoDoesNotMakeRoomForAnotherDemo() throws Exception {
		CompletableFuture<String> demo = start("demo", true);
		CompletableFuture<String> other = start("other demo", true);
		assertThat(order).containsExactly("demo");

		finish.countDown();

		assertThat(demo.get()).isEqualTo("demo");
		assertThat(other.get()).isEqualTo("other demo");
	}

	@Test
	void measuresSearches() throws Exception {
		CompletableFuture<String> stopped = start("a", false);
		start("b", false);
		assertThatThrownBy(() -> queue.run("c", false, EXPECTED, _ -> "")).isInstanceOf(SearchQueueFullException.class);
		CompletableFuture<String> replacing = start("a", false);
		finish.countDown();
		assertThatThrownBy(stopped::join).hasCauseInstanceOf(CancellationException.class);
		replacing.get();
		assertThatThrownBy(() -> queue.run("d", false, EXPECTED, _ -> {
			throw new IllegalStateException();
		})).isInstanceOf(IllegalStateException.class);

		assertThat(metrics.get("wegelust.search.rejected").counter().count()).isEqualTo(1);
		assertThat(metrics.get("wegelust.search.waiting").timer().count()).isEqualTo(4);
		assertThat(metrics.get("wegelust.search.duration").tag("outcome", "finished").timer().count()).isEqualTo(2);
		assertThat(metrics.get("wegelust.search.duration").tag("outcome", "stopped").timer().count()).isEqualTo(1);
		assertThat(metrics.get("wegelust.search.duration").tag("outcome", "failed").timer().count()).isEqualTo(1);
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
		assertThat(progress("a")).isNotNull();
		assertThat(progress("b")).isNull();
		queue.stop("a");
		assertThatThrownBy(search::join).hasCauseInstanceOf(CancellationException.class);
		assertThat(queue.<String>run("b", false, EXPECTED, _ -> "next")).isEqualTo("next");
	}

	@Test
	void continuesAfterAFailure() {
		assertThatThrownBy(() -> queue.run("a", false, EXPECTED, _ -> {
			throw new IllegalStateException("broken");
		})).hasMessage("broken");
		assertThat(queue.<String>run("a", false, EXPECTED, _ -> "next")).isEqualTo("next");
	}

	@Test
	void tellsHowLongItTakes() throws Exception {
		CompletableFuture<String> first = start("a", false);
		start("demo", true);
		start("b", false);
		assertThat(queue.status("a").ahead()).isZero();
		assertThat(queue.status("a").remaining()).isBetween(Duration.ofSeconds(20), EXPECTED);
		assertThat(queue.status("b").ahead()).isEqualTo(1);
		assertThat(queue.status("b").remaining()).isBetween(Duration.ofSeconds(20), EXPECTED);
		assertThat(queue.status("demo").ahead()).isEqualTo(2);
		assertThat(queue.status("demo").remaining()).isBetween(Duration.ofSeconds(50), EXPECTED.multipliedBy(2));

		finish.countDown();
		first.get();
		assertThat(queue.status("a")).isNull();
	}

	private Search.Progress progress(String session) {
		SearchQueue.Status status = queue.status(session);
		return status == null ? null : status.progress();
	}

	/** Returns when the search is known. It runs until {@link #finish}, or until it is stopped. */
	private CompletableFuture<String> start(String session, boolean demo) throws InterruptedException {
		Search.Progress before = progress(session);
		CompletableFuture<String> result = CompletableFuture.supplyAsync(() -> queue.run(session, demo, EXPECTED, search -> {
			search.report(SearchStep.WAYS, 0);
			order.add(session);
			while (finish.getCount() > 0 && !search.isStopped()) {
				Thread.onSpinWait();
			}
			return session;
		}), threads);
		while (progress(session) == null || progress(session) == before) {
			Thread.sleep(5);
		}
		// the first one starts at once
		Thread.sleep(20);
		return result;
	}
}
