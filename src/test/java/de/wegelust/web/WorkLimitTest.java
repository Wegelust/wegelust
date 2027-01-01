package de.wegelust.web;

import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Timeout(20)
class WorkLimitTest {

	private static final SignedInUser ANNA = new SignedInUser(1, "anna", Role.USER, false, null);
	private static final SignedInUser BEN = new SignedInUser(2, "ben", Role.USER, false, null);
	private static final SignedInUser DEMO = new SignedInUser(3, "demo", Role.DEMO, false, null);

	private final WorkLimit limit = new WorkLimit(Duration.ofMillis(300));
	private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
	private final CompletableFuture<String> finish = new CompletableFuture<>();

	@AfterEach
	void tearDown() {
		finish.complete("");
		threads.close();
	}

	@Test
	void othersOfTheSameUserHaveToWait() throws Exception {
		start(limit, ANNA, "1");
		start(limit, ANNA, "2");

		assertThatThrownBy(() -> limit.run(ANNA, "3", () -> "")).isInstanceOf(TooBusyException.class).hasMessageContaining("von dir");
		assertThat(limit.run(BEN, "3", () -> "b")).isEqualTo("b");

		Future<String> waiting = threads.submit(() -> limit.run(ANNA, "3", () -> "a"));
		finish.complete("");
		assertThat(waiting.get()).isEqualTo("a");
	}

	@Test
	void theDemoNeverTakesThePlacesOfOthers() throws Exception {
		start(limit, DEMO, "1");
		start(limit, DEMO, "2");

		assertThatThrownBy(() -> limit.run(DEMO, "3", () -> "")).isInstanceOf(TooBusyException.class).hasMessageContaining("Testkonto");
		start(limit, ANNA, "1");
		assertThat(limit.run(ANNA, "1", () -> "a")).isEqualTo("a");

		finish.complete("");
		assertThat(limit.run(DEMO, "3", () -> "d")).isEqualTo("d");
	}

	/** As many as a page asks for while the map is moved or something is typed. */
	@Test
	void manyShortOnesAreNoProblem() throws Exception {
		List<Future<String>> results = new ArrayList<>();
		for (int i = 0; i < WorkLimit.MAX_OPEN; i++) {
			results.add(threads.submit(() -> limit.run(DEMO, "1", () -> sleep(30))));
		}
		for (Future<String> result : results) {
			assertThat(result.get()).isEqualTo("done");
		}
	}

	@Test
	void onlySomeMayWait() throws Exception {
		WorkLimit patient = new WorkLimit(Duration.ofMinutes(1));
		start(patient, ANNA, "1");
		start(patient, ANNA, "1");
		List<Future<String>> waiting = new ArrayList<>();
		for (int i = 2; i < WorkLimit.MAX_OPEN; i++) {
			waiting.add(threads.submit(() -> patient.run(ANNA, "1", () -> "a")));
		}
		Thread.sleep(100);
		assertThatThrownBy(() -> patient.run(ANNA, "1", () -> "")).isInstanceOf(TooBusyException.class);

		finish.complete("");
		for (Future<String> result : waiting) {
			assertThat(result.get()).isEqualTo("a");
		}
	}

	@Test
	void failingMakesRoomAsWell() {
		for (int i = 0; i < 2 * WorkLimit.MAX_DEMO_OPEN; i++) {
			assertThatThrownBy(() -> limit.run(DEMO, "1", () -> {
				throw new IllegalStateException();
			})).isInstanceOf(IllegalStateException.class);
		}
		assertThat(limit.run(DEMO, "1", () -> "d")).isEqualTo("d");
	}

	private static String sleep(int millis) {
		try {
			Thread.sleep(millis);
			return "done";
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Returns as soon as it is running. It ends at the end of the test. */
	private void start(WorkLimit limit, SignedInUser user, String session) throws InterruptedException {
		CountDownLatch running = new CountDownLatch(1);
		threads.submit(() -> limit.run(user, session, () -> {
			running.countDown();
			return finish.join();
		}));
		running.await();
	}
}
