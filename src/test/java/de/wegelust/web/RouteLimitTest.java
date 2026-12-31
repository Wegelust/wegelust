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

		assertThatThrownBy(() -> limit.calculate(ANNA, () -> "c")).isInstanceOf(RoutingException.class).hasMessageContaining("andere Berechnungen");
		assertThat(limit.calculate(BEN, () -> "c")).isEqualTo("c");

		Future<String> waiting = threads.submit(() -> limit.calculate(ANNA, () -> "d"));
		finish.complete(null);
		assertThat(waiting.get()).isEqualTo("d");
	}

	@Test
	void stoppingMakesRoomAtOnce() throws Exception {
		Future<String> first = start(ANNA, "a");
		start(ANNA, "b");
		limit.stop(BEN, "a");
		assertThatThrownBy(() -> limit.calculate(ANNA, () -> "c")).isInstanceOf(RoutingException.class);

		limit.stop(ANNA, "a");

		assertThat(limit.calculate(ANNA, () -> "c")).isEqualTo("c");
		assertThatThrownBy(first::get).hasCauseInstanceOf(CancellationException.class);
	}

	@Test
	void stopsThoseThatWaitOrHaveNotArrivedYet() throws Exception {
		RouteLimit patient = new RouteLimit(Duration.ofMinutes(1));
		patient.stop(ANNA, "early");
		assertThatThrownBy(() -> patient.calculate(ANNA, "early", _ -> "")).isInstanceOf(CancellationException.class);

		CountDownLatch running = new CountDownLatch(2);
		for (int i = 0; i < 2; i++) {
			threads.submit(() -> patient.calculate(ANNA, () -> {
				running.countDown();
				return finish.join();
			}));
		}
		running.await();
		Future<String> waiting = threads.submit(() -> patient.calculate(ANNA, "waiting", _ -> ""));
		Thread.sleep(50);
		patient.stop(ANNA, "waiting");
		assertThatThrownBy(waiting::get).hasCauseInstanceOf(CancellationException.class);

		// none of the places got lost
		finish.complete(null);
		for (int i = 0; i < 3; i++) {
			assertThat(patient.calculate(ANNA, () -> "next")).isEqualTo("next");
		}
	}

	/** Returns as soon as it is running. It ends when it is stopped, or at the end of the test. */
	private Future<String> start(SignedInUser user, String id) throws InterruptedException {
		CountDownLatch running = new CountDownLatch(1);
		Future<String> result = threads.submit(() -> limit.calculate(user, id, stopped -> {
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
