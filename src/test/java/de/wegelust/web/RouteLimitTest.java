package de.wegelust.web;

import de.wegelust.routing.RoutingException;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Timeout(20)
class RouteLimitTest {

	private static final SignedInUser ANNA = new SignedInUser(1, "anna", Role.USER, false, null);
	private static final SignedInUser BEN = new SignedInUser(2, "ben", Role.USER, false, null);
	private static final SignedInUser DEMO = new SignedInUser(3, "demo", Role.DEMO, false, null);

	private final RouteLimit limit = new RouteLimit(Duration.ofMillis(300));
	private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
	private final CompletableFuture<Void> finish = new CompletableFuture<>();

	@AfterEach
	void tearDown() {
		finish.complete(null);
		threads.close();
	}

	@Test
	void othersOfTheSameUserHaveToWait() throws Exception {
		start(ANNA, "a");
		start(ANNA, "b");

		assertThatThrownBy(() -> limit.calculate(ANNA, "session", () -> "c")).isInstanceOf(RoutingException.class).hasMessageContaining("andere Berechnungen");
		assertThat(limit.calculate(BEN, "session", () -> "c")).isEqualTo("c");

		Future<String> waiting = threads.submit(() -> limit.calculate(ANNA, "session", () -> "d"));
		finish.complete(null);
		assertThat(waiting.get()).isEqualTo("d");
	}

	@Test
	void eachSessionOfTheDemoCountsOnItsOwnUpToALimit() throws Exception {
		start(DEMO, "1", "a");
		start(DEMO, "1", "b");
		assertThatThrownBy(() -> limit.calculate(DEMO, "1", () -> "c")).hasMessageContaining("andere Berechnungen");
		assertThat(limit.calculate(DEMO, "2", () -> "c")).isEqualTo("c");

		for (int i = 2; i < RouteLimit.MAX_DEMO; i++) {
			start(DEMO, "other " + i, "a");
		}
		assertThatThrownBy(() -> limit.calculate(DEMO, "2", () -> "c")).hasMessageContaining("Testkonto");
		assertThat(limit.calculate(ANNA, "2", () -> "c")).isEqualTo("c");

		limit.stop(DEMO, "2", "a");
		assertThatThrownBy(() -> limit.calculate(DEMO, "2", () -> "c")).hasMessageContaining("Testkonto");
		limit.stop(DEMO, "1", "a");
		Thread.sleep(50);
		assertThat(limit.calculate(DEMO, "2", () -> "c")).isEqualTo("c");
	}

	@Test
	void stoppingMakesRoomAtOnce() throws Exception {
		Future<String> first = start(ANNA, "a");
		start(ANNA, "b");
		limit.stop(BEN, "session", "a");
		assertThatThrownBy(() -> limit.calculate(ANNA, "session", () -> "c")).isInstanceOf(RoutingException.class);

		limit.stop(ANNA, "session", "a");

		assertThat(limit.calculate(ANNA, "session", () -> "c")).isEqualTo("c");
		assertThatThrownBy(first::get).hasCauseInstanceOf(CancellationException.class);
	}

	@Test
	void stopsThoseThatWaitOrHaveNotArrivedYet() throws Exception {
		RouteLimit patient = new RouteLimit(Duration.ofMinutes(1));
		patient.stop(ANNA, "session", "early");
		assertThatThrownBy(() -> patient.calculate(ANNA, "session", "early", _ -> "")).isInstanceOf(CancellationException.class);

		CountDownLatch running = new CountDownLatch(2);
		for (int i = 0; i < 2; i++) {
			threads.submit(() -> patient.calculate(ANNA, "session", () -> {
				running.countDown();
				return finish.join();
			}));
		}
		running.await();
		Future<String> waiting = threads.submit(() -> patient.calculate(ANNA, "session", "waiting", _ -> ""));
		Thread.sleep(50);
		patient.stop(ANNA, "session", "waiting");
		assertThatThrownBy(waiting::get).hasCauseInstanceOf(CancellationException.class);

		// none of the places got lost
		finish.complete(null);
		for (int i = 0; i < 3; i++) {
			assertThat(patient.calculate(ANNA, "session", () -> "next")).isEqualTo("next");
		}
	}

	/** Returns as soon as it is running. It ends when it is stopped, or at the end of the test. */
	private Future<String> start(SignedInUser user, String id) throws InterruptedException {
		return start(user, "session", id);
	}

	private Future<String> start(SignedInUser user, String session, String id) throws InterruptedException {
		CountDownLatch running = new CountDownLatch(1);
		Future<String> result = threads.submit(() -> limit.calculate(user, session, id, stopped -> {
			running.countDown();
			CompletableFuture.anyOf(stopped, finish).join();
			if (stopped.isDone()) {
				throw new CancellationException();
			}
			return id;
		}));
		running.await();
		return result;
	}
}
