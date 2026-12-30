package de.wegelust.map;

import com.sun.net.httpserver.HttpServer;
import de.wegelust.TestcontainersConfiguration;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "wegelust.base-url=https://wegelust.example")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SatelliteImagesTest {

	private static final String KEY = "AAPT-valid_key.0123456789";
	/** In the time zone of the application. Where the tests run it may still be yesterday. */
	private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Berlin"));
	private static HttpServer server;

	@Autowired
	private SatelliteImages satellite;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private MockMvc mvc;

	/** Answers like Esri. */
	@DynamicPropertySource
	static void esri(DynamicPropertyRegistry registry) throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/tile/0/0/0", exchange -> {
			boolean valid = exchange.getRequestURI().getQuery().startsWith("token=AAPT")
				&& "https://wegelust.example/".equals(exchange.getRequestHeaders().getFirst("Referer"));
			exchange.getResponseHeaders().set("Content-Type", valid ? "image/jpeg" : "application/json");
			byte[] body = (valid ? "image" : "{\"error\": {\"code\": 498}}").getBytes();
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.createContext("/style", exchange -> {
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(("token=" + KEY).equals(exchange.getRequestURI().getQuery()) ? 200 : 401, -1);
			exchange.close();
		});
		server.start();
		registry.add("wegelust.map.satellite-check-url", () -> "http://localhost:" + server.getAddress().getPort() + "/style");
		registry.add("wegelust.map.satellite-key-url", () -> "http://localhost:" + server.getAddress().getPort() + "/tile/{z}/{y}/{x}");
	}

	@AfterAll
	static void stop() {
		server.stop(0);
	}

	@BeforeEach
	void setUp() {
		satellite.removeKey();
	}

	@Test
	void needsAKey() {
		assertThat(satellite.url()).isEmpty();
		satellite.setKey(" " + KEY + " ", TODAY.plusDays(300));
		assertThat(satellite.url()).hasValueSatisfying(url -> assertThat(url).endsWith("/tile/{z}/{y}/{x}?token=" + KEY));
		assertThat(satellite.warning()).isEmpty();
		satellite.removeKey();
		assertThat(satellite.url()).isEmpty();
	}

	@Test
	void doesNotStoreAKeyThatEsriRejects() {
		satellite.setKey(KEY, TODAY.plusDays(300));
		assertThatThrownBy(() -> satellite.setKey("AAPT-other_key.0123456789", TODAY.plusDays(300))).isInstanceOf(MapKeyException.class);
		assertThatThrownBy(() -> satellite.setKey("\"><script>alert(1)</script>", TODAY)).isInstanceOf(MapKeyException.class);
		assertThatThrownBy(() -> satellite.setKey(KEY, TODAY.minusDays(1))).isInstanceOf(MapKeyException.class);
		assertThatThrownBy(() -> satellite.setKey(KEY, TODAY.plusYears(2))).isInstanceOf(MapKeyException.class);
		assertThat(satellite.key()).hasValueSatisfying(key -> assertThat(key.apiKey()).isEqualTo(KEY));
	}

	@Test
	void warnsBeforeTheKeyExpires() {
		satellite.setKey(KEY, TODAY.plusDays(20));
		assertThat(satellite.warning()).hasValueSatisfying(warning -> assertThat(warning).contains("bald"));
		assertThat(satellite.url()).isPresent();
		jdbc.sql("update map_key set expires_on = current_date - 2").update();
		assertThat(satellite.warning()).hasValueSatisfying(warning -> assertThat(warning).contains("abgelaufen"));
		assertThat(satellite.url()).isEmpty();
	}

	@Test
	void onlyAdminsSeeInTheNavigationThatTheKeyExpires() throws Exception {
		long id = users.insert("map-admin", "", Role.ADMIN);
		try {
			satellite.setKey(KEY, TODAY.plusDays(300));
			assertThat(settingsPage(id, Role.ADMIN)).doesNotContain("site-header__dot");
			satellite.setKey(KEY, TODAY.plusDays(20));
			assertThat(settingsPage(id, Role.ADMIN)).contains("site-header__dot", ">Hinweis<");
			assertThat(settingsPage(id, Role.USER)).doesNotContain("site-header__dot", ">Hinweis<");
		} finally {
			jdbc.sql("delete from app_user where id = :id").param("id", id).update();
		}
	}

	private String settingsPage(long id, Role role) throws Exception {
		return mvc.perform(get("/einstellungen").with(user(new SignedInUser(id, "map-admin", role, false, null))))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}
}
