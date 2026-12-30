package de.wegelust.garmin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.wegelust.TestcontainersConfiguration;
import de.wegelust.WegelustProperties;
import de.wegelust.fit.FitFiles;
import de.wegelust.garmin.GarminProgress.State;
import de.wegelust.geo.Coordinate;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Against a server that answers like Garmin. */
@SpringBootTest(properties = "wegelust.garmin.encryption-key=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class GarminTest {

	private static final String KEY = "valid-key-0123456789";
	private static final Instant START = Instant.parse("2026-05-01T10:00:00Z");
	private static final Duration LONG = Duration.ofSeconds(20);
	/** Smaller than what is requested, as it may happen. */
	private static final int PAGE_SIZE = 2;

	/** The entries of the list by id. */
	private static final Map<Long, String> LIST = new TreeMap<>();
	private static final Map<Long, byte[]> FILES = new ConcurrentHashMap<>();
	private static final Map<Long, Integer> ERRORS = new ConcurrentHashMap<>();
	private static final List<Long> DOWNLOADS = new CopyOnWriteArrayList<>();
	private static volatile CountDownLatch blocked = new CountDownLatch(0);
	private static HttpServer server;

	@Autowired
	private WegelustProperties properties;
	@Autowired
	private GarminService garmin;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private UserRepository users;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private MockMvc mvc;

	private long anna;

	@DynamicPropertySource
	static void garmin(DynamicPropertyRegistry registry) throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
		server.createContext("/personalapitoken-service/personal-api/personal-api-key/token", exchange -> {
			boolean valid = exchange.getRequestMethod().equals("POST") && ("ApiKey " + KEY).equals(authorization(exchange));
			answer(exchange, valid ? 200 : 401, "token".getBytes());
		});
		server.createContext("/activitylist-service/activities/search/activities", exchange -> {
			Matcher start = Pattern.compile("activityType=cycling&start=(\\d+)").matcher(exchange.getRequestURI().getQuery());
			boolean valid = start.find() && "Bearer token".equals(authorization(exchange));
			answer(exchange, valid ? 200 : 400, valid ? LIST.values().stream().skip(Integer.parseInt(start.group(1))).limit(PAGE_SIZE)
				.collect(Collectors.joining(",", "[", "]")).getBytes(StandardCharsets.UTF_8) : new byte[0]);
		});
		server.createContext("/download-service/files/activity/", exchange -> {
			long id = Long.parseLong(exchange.getRequestURI().getPath().replaceFirst(".*/", ""));
			DOWNLOADS.add(id);
			try {
				blocked.await(20, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			if (!exchange.getRequestHeaders().getFirst("Accept").contains("application/x-zip-compressed")) {
				answer(exchange, 406, new byte[0]);
			} else if (ERRORS.containsKey(id)) {
				answer(exchange, ERRORS.get(id), new byte[0]);
			} else {
				// to another host, which must not get the token
				exchange.getResponseHeaders().set("Location", "http://127.0.0.1:" + server.getAddress().getPort() + "/storage/" + id);
				answer(exchange, 302, new byte[0]);
			}
		});
		server.createContext("/storage/", exchange -> answer(exchange, authorization(exchange) == null ? 200 : 400,
			FILES.get(Long.parseLong(exchange.getRequestURI().getPath().replaceFirst(".*/", "")))));
		server.start();
		registry.add("wegelust.garmin.url", () -> "http://localhost:" + server.getAddress().getPort());
	}

	private static String authorization(HttpExchange exchange) {
		return exchange.getRequestHeaders().getFirst("Authorization");
	}

	private static void answer(HttpExchange exchange, int status, byte[] body) throws IOException {
		exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
	}

	@AfterAll
	static void stop() {
		server.stop(0);
	}

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording cascade").update();
		anna = users.insert("anna", "", Role.USER);
		LIST.clear();
		FILES.clear();
		ERRORS.clear();
		DOWNLOADS.clear();
		blocked = new CountDownLatch(0);
	}

	private static void addRide(long id, String name, String type, byte[] fit) {
		LIST.put(id, """
			{"activityId": %d, "activityName": "%s", "activityType": {"typeKey": "%s"}, "startLatitude": %s}"""
			.formatted(id, name, type, fit == null ? null : "49.0"));
		if (fit != null) {
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(output)) {
				zip.putNextEntry(new ZipEntry(id + "_ACTIVITY.fit"));
				zip.write(fit);
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
			FILES.put(id, output.toByteArray());
		}
	}

	/** One hour long, each on another day. */
	private static byte[] ride(int day) {
		return FitFiles.ride(START.plus(Duration.ofDays(day)), 60,
			IntStream.rangeClosed(0, 60).mapToObj(i -> new Coordinate(8, 49 + i * 0.002, 100.0)).toList());
	}

	private GarminProgress fetch() throws InterruptedException {
		garmin.start(anna);
		garmin.await(anna, LONG);
		return garmin.progress(anna).orElseThrow();
	}

	@Test
	void fetchesOnlyWhatIsNew() throws Exception {
		garmin.setKey(anna, KEY, null);
		addRide(1, "Albtal", "road_biking", ride(1));
		addRide(2, "", "gravel_cycling", ride(2));
		addRide(3, "Rolle", "indoor_cycling", null);
		addRide(4, "Turmberg", "cycling", ride(4));
		addRide(5, "Königstuhl", "mountain_biking", ride(5));

		GarminProgress first = fetch();
		assertThat(first.state()).isEqualTo(State.DONE);
		assertThat(first.total()).isEqualTo(4);
		assertThat(first.imported()).isEqualTo(4);
		assertThat(recordings.findAll(anna)).extracting(RecordingSummary::name).containsExactly("Königstuhl", "Turmberg", "Fahrt vom 03.05.2026", "Albtal");
		assertThat(recordings.findAll(anna)).extracting(RecordingSummary::bike).containsExactly(Bike.MTB, Bike.ROAD, Bike.GRAVEL, Bike.ROAD);
		assertThat(garmin.account(anna).orElseThrow().lastFetchedAt()).isNotNull();

		// a deleted ride does not come back, also with another key
		recordings.delete(anna, recordings.findAll(anna).getLast().id());
		garmin.removeKey(anna);
		garmin.setKey(anna, KEY, null);
		DOWNLOADS.clear();
		addRide(6, "Rheinauen", "cycling", ride(6));
		assertThat(fetch().imported()).isEqualTo(1);
		assertThat(DOWNLOADS).containsExactly(6L);
		assertThat(recordings.findAll(anna)).hasSize(4);
	}

	@Test
	void recognizesRidesThatHaveBeenUploaded() throws Exception {
		garmin.setKey(anna, KEY, null);
		addRide(1, "Albtal", "cycling", ride(1));
		fetch();
		jdbc.sql("delete from recording_source").update();

		GarminProgress again = fetch();
		assertThat(again.imported()).isZero();
		assertThat(again.duplicates()).isEqualTo(1);
		assertThat(recordings.findAll(anna)).hasSize(1);
		assertThat(jdbc.sql("select recording_id from recording_source").query(Long.class).single())
			.isEqualTo(recordings.findAll(anna).getFirst().id());
	}

	@Test
	void singleRidesMayFail() throws Exception {
		garmin.setKey(anna, KEY, null);
		addRide(1, "Fehlt", "cycling", ride(1));
		ERRORS.put(1L, 404);
		addRide(2, "Kaputt", "cycling", new byte[]{1, 2, 3});
		addRide(3, "Albtal", "cycling", ride(3));

		GarminProgress progress = fetch();
		assertThat(progress.state()).isEqualTo(State.DONE);
		assertThat(progress.failed()).containsExactly("Fehlt", "Kaputt");
		assertThat(progress.imported()).isEqualTo(1);

		ERRORS.clear();
		assertThat(fetch().imported()).isEqualTo(1);
	}

	@Test
	void continuesLaterIfGarminLimitsTheRequests() throws Exception {
		garmin.setKey(anna, KEY, null);
		addRide(1, "Albtal", "cycling", ride(1));
		addRide(2, "Turmberg", "cycling", ride(2));
		ERRORS.put(2L, 429);

		GarminProgress progress = fetch();
		assertThat(progress.state()).isEqualTo(State.FAILED);
		assertThat(progress.problem()).matches("Garmin hat den Import am \\d{2}\\.\\d{2}\\.\\d{4} um \\d{2}:\\d{2} Uhr angehalten\\. .*später.*");
		assertThat(progress.keyRejected()).isFalse();
		assertThat(progress.imported()).isEqualTo(1);
		assertThat(garmin.account(anna).orElseThrow().lastFetchedAt()).isNotNull();

		ERRORS.clear();
		DOWNLOADS.clear();
		assertThat(fetch().imported()).isEqualTo(1);
		assertThat(DOWNLOADS).containsExactly(2L);
	}

	@Test
	void runsOnlyOnceAndCanBeStopped() throws Exception {
		garmin.setKey(anna, KEY, null);
		addRide(1, "Albtal", "cycling", ride(1));
		addRide(2, "Turmberg", "cycling", ride(2));
		blocked = new CountDownLatch(1);
		SignedInUser user = new SignedInUser(anna, "anna", Role.USER, false, null);

		// the first answer does not wait for the end
		mvc.perform(post("/api/import/garmin").with(user(user)).with(csrf())).andExpect(status().isOk())
			.andExpect(jsonPath("$.progress.state").value("LOADING"))
			.andExpect(jsonPath("$.progress.total").value(2))
			.andExpect(jsonPath("$.progress.done").value(0))
			.andExpect(jsonPath("$.progress.secondsLeft").isNumber());
		garmin.start(anna);
		garmin.stop(anna);
		blocked.countDown();
		mvc.perform(delete("/api/import/garmin").with(user(user)).with(csrf()))
			.andExpect(jsonPath("$.progress.state").value("STOPPED"))
			.andExpect(jsonPath("$.progress.imported").value(1));
		assertThat(DOWNLOADS).containsExactly(1L);
	}

	@Test
	void storesOnlyKeysThatGarminAcceptsAndNeverShowsThem() throws Exception {
		SignedInUser user = new SignedInUser(anna, "anna", Role.USER, false, null);
		mvc.perform(get("/api/import/garmin").with(user(user))).andExpect(jsonPath("$.connected").value(false));
		mvc.perform(post("/api/import/garmin").with(user(user)).with(csrf())).andExpect(status().isConflict());
		mvc.perform(post("/einstellungen/dienste/garmin").with(user(user)).with(csrf()).param("key", "wrong-key-0123456789").param("expiresOn", ""))
			.andExpect(redirectedUrl("/einstellungen/dienste")).andExpect(flash().attribute("garminError", containsString("nicht an")));
		assertThat(garmin.account(anna)).isEmpty();
		assertThatThrownBy(() -> garmin.setKey(anna, "with\nline break", null)).isInstanceOf(GarminException.class);
		assertThatThrownBy(() -> garmin.setKey(anna, KEY, today().minusDays(2))).isInstanceOf(GarminException.class);

		mvc.perform(post("/einstellungen/dienste/garmin").with(user(user)).with(csrf()).param("key", " " + KEY + " ").param("expiresOn", "2099-01-31"))
			.andExpect(flash().attribute("garminSaved", true));
		mvc.perform(get("/einstellungen/dienste").with(user(user))).andExpect(status().isOk())
			.andExpect(content().string(containsString("31.01.2099")))
			.andExpect(content().string(not(containsString(KEY))));
		mvc.perform(get("/import").with(user(user))).andExpect(content().string(containsString("id=\"garmin-rides\"")));
		assertThat(new String(jdbc.sql("select api_key from garmin_account").query((rs, _) -> rs.getBytes(1)).single(),
			StandardCharsets.ISO_8859_1)).doesNotContain(KEY);
	}

	@Test
	void showsWithTheKeyWhenRidesHaveBeenFetched() throws Exception {
		SignedInUser user = new SignedInUser(anna, "anna", Role.USER, false, null);
		garmin.setKey(anna, KEY, null);
		mvc.perform(get("/einstellungen/dienste").with(user(user)))
			.andExpect(content().string(containsString("Mit diesem Key noch nichts importiert")));

		fetch();
		mvc.perform(get("/einstellungen/dienste").with(user(user)))
			.andExpect(content().string(containsString("Zuletzt importiert am ")));
	}

	@Test
	void showsWithTheKeyWhenAFetchHasEndedEarly() throws Exception {
		SignedInUser user = new SignedInUser(anna, "anna", Role.USER, false, null);
		garmin.setKey(anna, KEY, null);
		addRide(1, "Albtal", "cycling", ride(1));
		ERRORS.put(1L, 429);
		assertThat(fetch().state()).isEqualTo(State.FAILED);
		mvc.perform(get("/einstellungen/dienste").with(user(user)))
			.andExpect(content().string(containsString("Mit diesem Key noch nichts importiert")));

		ERRORS.clear();
		addRide(2, "Turmberg", "cycling", ride(2));
		ERRORS.put(2L, 429);
		assertThat(fetch().state()).isEqualTo(State.FAILED);
		mvc.perform(get("/einstellungen/dienste").with(user(user)))
			.andExpect(content().string(containsString("Zuletzt importiert am ")));

		// what another key has fetched does not count
		garmin.removeKey(anna);
		garmin.setKey(anna, KEY, null);
		mvc.perform(get("/einstellungen/dienste").with(user(user)))
			.andExpect(content().string(containsString("Mit diesem Key noch nichts importiert")));
	}

	@Test
	void aNewKeyCanBeEnteredAfterRemovingTheOldOne() throws Exception {
		SignedInUser user = new SignedInUser(anna, "anna", Role.USER, false, null);
		String field = "name=\"key\"";
		mvc.perform(get("/einstellungen/dienste").with(user(user))).andExpect(content().string(containsString(field)))
			.andExpect(content().string(containsString("Auf eigene Verantwortung")));

		garmin.setKey(anna, KEY, today().plusDays(1));
		mvc.perform(get("/einstellungen/dienste").with(user(user))).andExpect(content().string(not(containsString(field))))
			.andExpect(content().string(containsString("Gültig bis ")));
		jdbc.sql("update garmin_account set expires_on = current_date - 2").update();
		mvc.perform(get("/einstellungen/dienste").with(user(user))).andExpect(content().string(not(containsString(field))))
			.andExpect(content().string(containsString("Abgelaufen am ")));

		mvc.perform(post("/einstellungen/dienste/garmin/entfernen").with(user(user)).with(csrf()))
			.andExpect(redirectedUrl("/einstellungen/dienste")).andExpect(flash().attribute("garminRemoved", true));
		mvc.perform(get("/einstellungen/dienste").with(user(user))).andExpect(content().string(containsString(field)));
	}

	@ParameterizedTest
	@CsvSource(nullValues = "never", value = {
		"never, never", "22, never", "21, läuft in 3 Wochen ab", "20, läuft in 20 Tagen ab", "14, läuft in 2 Wochen ab",
		"7, läuft in 7 Tagen ab", "4, läuft in 4 Tagen ab", "1, läuft morgen ab", "0, läuft heute ab", "-1, ist abgelaufen"})
	void warnsThreeWeeksBeforeTheKeyExpires(@Nullable Integer days, @Nullable String warning) throws Exception {
		garmin.setKey(anna, KEY, null);
		jdbc.sql("update garmin_account set expires_on = :date")
			.param("date", days == null ? null : today().plusDays(days), Types.DATE).update();

		String page = mvc.perform(get("/einstellungen/dienste").with(user(new SignedInUser(anna, "anna", Role.USER, false, null))))
			.andReturn().getResponse().getContentAsString();
		String settings = mvc.perform(get("/einstellungen").with(user(new SignedInUser(anna, "anna", Role.USER, false, null))))
			.andReturn().getResponse().getContentAsString();
		if (warning == null) {
			assertThat(page).doesNotContain("title=\"Der API-Key ");
			assertThat(settings).doesNotContain("title=\"Garmin: ").doesNotContain("site-header__dot");
		} else {
			assertThat(page).containsOnlyOnce("title=\"Der API-Key " + warning + "\"").contains("aria-label=\"Der API-Key " + warning + "\"");
			assertThat(settings).containsOnlyOnce("title=\"Garmin: Der API-Key " + warning + "\"").contains("site-header__dot");
		}
	}

	@Test
	void aKeyBelongsToOneUser() throws Exception {
		garmin.setKey(anna, KEY, null);
		addRide(1, "Albtal", "cycling", ride(1));
		SignedInUser ben = new SignedInUser(users.insert("ben", "", Role.USER), "ben", Role.USER, false, null);
		fetch();

		mvc.perform(get("/api/import/garmin").with(user(ben))).andExpect(jsonPath("$.connected").value(false))
			.andExpect(jsonPath("$.progress").isEmpty());
		assertThat(recordings.findAll(ben.id())).isEmpty();
	}

	@Test
	void isNotForTheSharedAccount() throws Exception {
		SignedInUser demo = new SignedInUser(99, "demo", Role.DEMO, false, null);
		mvc.perform(get("/api/import/garmin").with(user(demo))).andExpect(status().isForbidden());
		mvc.perform(post("/api/import/garmin").with(user(demo)).with(csrf())).andExpect(status().isForbidden());
		mvc.perform(post("/einstellungen/dienste/garmin").with(user(demo)).with(csrf()).param("key", KEY)).andExpect(status().isForbidden());
	}

	/** Like for the application. Where the tests run it may still be yesterday. */
	private LocalDate today() {
		return LocalDate.now(properties.timeZone());
	}
}
