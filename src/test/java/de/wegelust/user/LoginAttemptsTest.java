package de.wegelust.user;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptsTest {

	private Instant now = Instant.parse("2026-12-29T12:00:00Z");
	private final LoginAttempts attempts = new LoginAttempts(() -> now);

	@Test
	void slowsDownAnAddressWhateverTheUser() {
		IntStream.range(0, LoginAttempts.MAX_PER_ADDRESS)
			.forEach(i -> assertThat(attempts.start("user" + i, "1.2.3.4")).isTrue());
		assertThat(attempts.start("anna", "1.2.3.4")).isFalse();
		assertThat(attempts.start("anna", "1.2.3.5")).isTrue();

		now = now.plus(LoginAttempts.WINDOW).minus(Duration.ofSeconds(1));
		assertThat(attempts.start("anna", "1.2.3.4")).isFalse();
		now = now.plusSeconds(1);
		assertThat(attempts.start("anna", "1.2.3.4")).isTrue();
	}

	@Test
	void slowsDownAUserWhateverTheAddress() {
		IntStream.range(0, LoginAttempts.MAX_PER_USER)
			.forEach(i -> assertThat(attempts.start(i % 2 == 0 ? "anna" : "Anna ", "1.2.3." + i)).isTrue());
		assertThat(attempts.start("anna", "1.2.3.200")).isFalse();
		assertThat(attempts.start("ben", "1.2.3.201")).isTrue();
	}

	@Test
	void knowingOnePasswordDoesNotGiveNewAttempts() {
		for (int i = 1; i < LoginAttempts.MAX_PER_ADDRESS; i++) {
			assertThat(attempts.start("anna", "1.2.3.4")).isTrue();
		}
		assertThat(attempts.start("demo", "1.2.3.4")).isTrue();
		attempts.succeeded("demo", "1.2.3.4");
		assertThat(attempts.start("anna", "1.2.3.4")).isTrue();
		assertThat(attempts.start("anna", "1.2.3.4")).isFalse();
	}

	@Test
	void addressesOfOneCustomerCountTogether() {
		assertThat(LoginAttempts.network("2001:db8:1:2:3:4:5:6")).isEqualTo(LoginAttempts.network("2001:db8:1:2::1"))
			.isNotEqualTo(LoginAttempts.network("2001:db8:1:3::1"));
		assertThat(LoginAttempts.network("1.2.3.4")).isNotEqualTo(LoginAttempts.network("1.2.3.5"));
	}

	@Test
	void slowsDownALargeNetworkWithManyAddresses() {
		for (int i = 0; i < LoginAttempts.MAX_PER_NETWORK; i++) {
			assertThat(attempts.start("user" + i, "2001:db8:1:" + i + "::1")).isTrue();
		}
		assertThat(attempts.start("anna", "2001:db8:1:ff::1")).isFalse();
		assertThat(attempts.start("anna", "2001:db8:2::1")).isTrue();
		attempts.succeeded("user1", "2001:db8:1:1::1");
		assertThat(attempts.start("anna", "2001:db8:1:fe::1")).isTrue();
	}
}
