package de.wegelust.usage;

import de.wegelust.TestcontainersConfiguration;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class UsageTest {

	@Autowired
	private JdbcClient jdbc;

	private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
	private Usage usage;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, spring_session cascade").update();
		usage = new Usage(jdbc, metrics);
	}

	@Test
	void countsTheDemoSeparately() {
		usage.signedIn(false);
		usage.signedIn(true);
		usage.signedIn(true);
		usage.tourSaved(true);

		assertThat(count("sign.ins", "account")).isEqualTo(1);
		assertThat(count("sign.ins", "demo")).isEqualTo(2);
		assertThat(count("tours", "account")).isZero();
		assertThat(count("tours", "demo")).isEqualTo(1);
		assertThat(count("routes", "demo")).isZero();
	}

	@Test
	void countsUsersOnceAndEachVisitorOfTheDemo() {
		addUser("anna", "USER");
		addUser("ben", "ADMIN");
		addUser("demo", "DEMO");
		addSession("anna", Duration.ofHours(1));
		addSession("anna", Duration.ofHours(2));
		addSession("ben", Duration.ofDays(3));
		addSession("demo", Duration.ofHours(1));
		addSession("demo", Duration.ofHours(2));
		addSession("demo", Duration.ofDays(8));

		usage.countActive();

		assertThat(active("account", "1")).isEqualTo(1);
		assertThat(active("account", "7")).isEqualTo(2);
		assertThat(active("demo", "1")).isEqualTo(2);
		assertThat(active("demo", "7")).isEqualTo(2);
	}

	private double count(String name, String who) {
		return metrics.get("wegelust.usage." + name).tag("who", who).counter().count();
	}

	private double active(String who, String days) {
		return metrics.get("wegelust.usage.active").tag("who", who).tag("days", days).gauge().value();
	}

	private void addUser(String name, String role) {
		jdbc.sql("insert into app_user (username, password_hash, role) values (:name, '', :role)").param("name", name).param("role", role).update();
	}

	private void addSession(String user, Duration age) {
		long accessed = Instant.now().minus(age).toEpochMilli();
		jdbc.sql("""
				insert into spring_session (primary_id, session_id, creation_time, last_access_time, max_inactive_interval, expiry_time, principal_name)
				values (:id, :id, :accessed, :accessed, 1209600, :accessed + 1209600000, :user)""")
			.param("id", UUID.randomUUID().toString()).param("accessed", accessed).param("user", user).update();
	}
}
