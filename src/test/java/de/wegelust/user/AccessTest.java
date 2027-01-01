package de.wegelust.user;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.Coordinate;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.NewRecording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.settings.RememberedRepository;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.tour.TourRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who may see and do what. */
@SpringBootTest(properties = "wegelust.users.storage-limit=20KB")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Import(TestcontainersConfiguration.class)
class AccessTest {

	private static final String PASSWORD = "ein langes Passwort";
	private static final List<Coordinate> LINE = IntStream.rangeClosed(0, 25)
		.mapToObj(i -> new Coordinate(8, 49 + i * 0.004)).toList();
	private static final RememberedPoi BAKERY = new RememberedPoi("node/1", PoiType.BAKERY, "Annas Bäcker", null, null, false, false, 8, 49);

	/** Everything else needs a login. */
	private static final Set<String> PUBLIC = Set.of("GET /", "POST /demo", "GET /datenschutz", "GET /anmelden", "/error", "GET /einladung/{token}", "POST /einladung/{token}",
		"GET /passwort/{token}", "POST /passwort/{token}", "GET /impressum", "GET /offline/startseite", "GET /offline/hinweis", "GET /geteilt/{token}", "GET /geteilt/{token}/daten",
		"GET /geteilt/{token}/gpx", "GET /geteilt/{token}/bilder/{picture}", "GET /geteilt/{token}/bilder/{picture}/klein");

	private static final String TOUR = """
		{"name": "Fremd", "mode": "A_TO_B", "profile": "GRAVEL_UNPAVED", "pois": [], "waypointPois": [],
		 "waypoints": [{"lon": 8.0, "lat": 49.0}, {"lon": 8.0, "lat": 49.1}]}""";

	/** What the endpoints with an id need to get as far as looking for it. */
	private static final Map<String, String> PARAMETERS = Map.of("POST /touren/{id}/details", "name=Neu",
		"POST /aufzeichnungen/{id}/details", "name=Neu&bike=GRAVEL");

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private TourRepository tours;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private SettingsRepository settings;
	@Autowired
	private RememberedRepository remembered;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private RequestMappingHandlerMapping requestMappingHandlerMapping;
	@MockitoBean
	private RoutingProvider routing;

	private SignedInUser anna;
	private SignedInUser ben;
	private long tour;
	private long recording;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording, spring_session cascade").update();
		String hash = encoder.encode(PASSWORD);
		anna = new SignedInUser(users.insert("Anna", hash, Role.USER), "Anna", Role.USER, false, null);
		ben = new SignedInUser(users.insert("ben", hash, Role.USER), "ben", Role.USER, false, null);
		tour = tours.insertImported(anna.id(), "Annas Tour", Bike.ROAD, List.of(BAKERY), LINE, 11_000, 0, "hash").orElseThrow();
		recording = recordings.insert(anna.id(), new NewRecording("Annas Fahrt", Bike.ROAD, Instant.now(), LINE, List.of(), 11_000, 0,
			null, "<gpx/>".getBytes(StandardCharsets.UTF_8), null, "hash")).orElseThrow();
		when(routing.route(any(), any(), any())).thenReturn(new RoutingProvider.Leg(LINE, 0));
	}

	/** For example "GET /touren/{id}". */
	private Set<String> endpoints() {
		Set<String> result = new TreeSet<>();
		requestMappingHandlerMapping.getHandlerMethods().keySet().forEach(mapping -> mapping.getPatternValues().forEach(path -> {
			Set<RequestMethod> methods = mapping.getMethodsCondition().getMethods();
			if (methods.isEmpty()) {
				result.add(path);
			}
			methods.forEach(method -> result.add(method + " " + path));
		}));
		return result;
	}

	private static MockHttpServletRequestBuilder requestFor(String endpoint) {
		String[] parts = endpoint.split(" ");
		return request(HttpMethod.valueOf(parts[0]), parts[1].replaceAll("\\{[^}]*}", "1"));
	}

	@Test
	void everythingNeedsALogin() throws Exception {
		Map<String, Integer> open = new TreeMap<>();
		for (String endpoint : endpoints()) {
			if (PUBLIC.contains(endpoint)) {
				continue;
			}
			MvcResult result = mvc.perform(requestFor(endpoint).with(csrf())).andReturn();
			String location = result.getResponse().getRedirectedUrl();
			boolean closed = endpoint.contains(" /api/") ? result.getResponse().getStatus() == 401
				: location != null && location.endsWith("/anmelden");
			if (!closed) {
				open.put(endpoint, result.getResponse().getStatus());
			}
		}
		assertThat(open).isEmpty();
		assertThat(endpoints()).hasSizeGreaterThan(30).containsAll(PUBLIC);
		mvc.perform(post("/einladung/1").with(csrf()).param("username", "eve").param("password", PASSWORD).param("repeated", PASSWORD))
			.andExpect(content().string(containsString("gilt nicht mehr")));
		assertThat(users.findByName("eve")).isEmpty();
		mvc.perform(get("/actuator/env")).andExpect(status().is3xxRedirection());
		mvc.perform(get("/actuator/env").with(user(anna))).andExpect(status().isForbidden());
		mvc.perform(get("/touren").header("X-Requested-With", "fetch")).andExpect(status().isUnauthorized());
		mvc.perform(get("/").header("X-Requested-With", "fetch")).andExpect(status().isUnauthorized());
	}

	@Test
	void theAdministrationIsOnlyForAdmins() throws Exception {
		SignedInUser admin = new SignedInUser(users.insert("chef", "", Role.ADMIN), "chef", Role.ADMIN, false, null);
		Set<String> administration = new TreeSet<>(endpoints().stream().filter(endpoint -> endpoint.contains("/verwaltung")).toList());
		assertThat(administration).hasSizeGreaterThan(7);
		for (String endpoint : administration) {
			for (SignedInUser user : List.of(anna, new SignedInUser(99, "demo", Role.DEMO, false, null))) {
				assertThat(mvc.perform(requestFor(endpoint).with(user(user)).with(csrf())).andReturn().getResponse().getStatus())
					.as(endpoint).isEqualTo(403);
			}
		}
		mvc.perform(get("/verwaltung/nutzer").with(user(admin))).andExpect(status().isOk())
			.andExpect(content().string(not(containsString("Annas Tour"))));
		for (String tab : List.of("nutzer", "regionen", "karten")) {
			mvc.perform(get("/verwaltung/" + tab).with(user(admin))).andExpect(status().isOk())
				.andExpect(content().string(containsString("data-view=\"administration\"")))
				.andExpect(content().string(containsString("href=\"/verwaltung/" + tab + "\" aria-current=\"page\"")));
		}
	}

	/** Knowing the password of an account with a second factor is not enough for anything. */
	@Test
	void nothingWorksBeforeTheSecondFactor() throws Exception {
		for (SignInStep step : SignInStep.values()) {
			SignedInUser admin = new SignedInUser(anna.id(), "Anna", Role.ADMIN, false, null);
			for (String endpoint : endpoints()) {
				boolean allowed = PUBLIC.contains(endpoint) || (step == SignInStep.PASSKEY ? endpoint.contains(" /anmelden/passkey")
					: endpoint.contains(" /passkeys") || endpoint.contains(" /anmelden/einrichten"));
				if (allowed) {
					continue;
				}
				MvcResult result = mvc.perform(requestFor(endpoint).with(csrf())
					.with(authentication(SignIn.withAuthorities(admin, step.authorities(), null)))).andReturn();
				assertThat(result.getResponse().getStatus()).as(step + " " + endpoint).isIn(302, 401);
				if (result.getResponse().getStatus() == 302) {
					assertThat(result.getResponse().getRedirectedUrl()).as(step + " " + endpoint).isEqualTo(step.path());
				}
			}
		}
		assertThat(tours.findAll(anna.id())).hasSize(1);
	}

	@Test
	void everyChangeNeedsAToken() throws Exception {
		for (String endpoint : endpoints()) {
			if (!endpoint.startsWith("GET ") && endpoint.contains(" ")) {
				// apps have no session, so one does not count there at all
				int expected = endpoint.equals("POST /api/rides") ? 401 : 403;
				assertThat(mvc.perform(requestFor(endpoint).with(user(anna))).andReturn().getResponse().getStatus())
					.as(endpoint).isEqualTo(expected);
			}
		}
		assertThat(tours.findAll(anna.id())).hasSize(1);
	}

	/** Also finds new endpoints, as long as they name their parameter "id". */
	@Test
	void whatBelongsToOthersDoesNotExist() throws Exception {
		Set<String> withId = new TreeSet<>(endpoints().stream().filter(endpoint -> endpoint.contains("{id}")).toList());
		assertThat(withId).hasSizeGreaterThan(14);
		for (String endpoint : withId) {
			String[] parts = endpoint.split(" ");
			long id = parts[1].contains("aufzeichnungen") || parts[1].contains("recordings") ? recording : tour;
			String path = parts[1].replace("{id}", "" + id);
			if (path.endsWith("/bilder")) {
				mvc.perform(multipart(path).file(new MockMultipartFile("files", new byte[]{1})).with(user(ben)).with(csrf()))
					.andExpect(status().isNotFound());
				continue;
			}
			MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(parts[0]), path).with(user(ben)).with(csrf());
			if (parts[0].equals("PUT")) {
				request.contentType(MediaType.APPLICATION_JSON).content(TOUR);
			}
			String parameters = PARAMETERS.get(endpoint);
			for (String parameter : parameters == null ? new String[0] : parameters.split("&")) {
				request.param(parameter.split("=")[0], parameter.split("=")[1]);
			}
			int status = mvc.perform(request).andReturn().getResponse().getStatus();
			assertThat(status).as(endpoint).isEqualTo(404);
		}
		assertThat(tours.findById(anna.id(), tour)).hasValueSatisfying(found -> {
			assertThat(found.name()).isEqualTo("Annas Tour");
			assertThat(found.bike()).isEqualTo(Bike.ROAD);
		});
		assertThat(recordings.findById(anna.id(), recording)).hasValueSatisfying(found -> {
			assertThat(found.name()).isEqualTo("Annas Fahrt");
			assertThat(found.bike()).isEqualTo(Bike.ROAD);
		});
	}

	@Test
	void listsContainOnlyTheirOwn() throws Exception {
		for (String path : List.of("/api/tours/lines", "/api/recordings/lines", "/api/heatmap")) {
			mvc.perform(get(path).with(user(anna))).andExpect(jsonPath("$.features", hasSize(1)));
			mvc.perform(get(path).with(user(ben))).andExpect(jsonPath("$.features", hasSize(0)));
		}
		for (String path : List.of("/touren", "/aufzeichnungen", "/")) {
			mvc.perform(get(path).with(user(ben))).andExpect(status().isOk()).andExpect(content().string(not(containsString("Annas"))));
		}
	}

	@Test
	void everybodyHasTheirOwnPlacesAndSettings() throws Exception {
		mvc.perform(post("/api/tours").with(user(ben)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
			{"name": "Bens Tour", "mode": "A_TO_B", "profile": "GRAVEL_UNPAVED", "waypointPois": [],
			 "waypoints": [{"lon": 8.0, "lat": 49.0}, {"lon": 8.0, "lat": 49.1}],
			 "pois": [{"id": "node/1", "type": "BAKERY", "name": "Untergeschoben", "website": "https://boese.example", "lon": 8.0, "lat": 49.0}]}"""))
			.andExpect(status().isOk());
		assertThat(tours.findById(anna.id(), tour).orElseThrow().pois()).containsExactly(BAKERY);

		mvc.perform(put("/api/settings").with(user(ben)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
			{"pauseMinutes": 9, "climbMinLengthMeters": 800, "climbMinGradientPercent": 4, "roadSpeed": 30, "gravelSpeed": 20, "mtbSpeed": 13}"""))
			.andExpect(status().isOk());
		mvc.perform(put("/api/remembered/map").with(user(ben)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
			{"baseMap": "SATELLITE", "cycleRoutes": true, "cycleRoutesOpacity": 80, "mtbTrails": true, "mtbTrailsOpacity": 70, "hillshading": false,
			 "hillshadingOpacity": 45, "contours": true, "contoursOpacity": 10, "terrain": true, "heatmap": "GRAVEL"}""")).andExpect(status().isOk());
		assertThat(settings.get(ben.id()).pauseMinutes()).isEqualTo(9);
		assertThat(settings.get(anna.id())).isEqualTo(Settings.DEFAULTS);
		assertThat(remembered.get(anna.id())).isNotEqualTo(remembered.get(ben.id()));
	}

	@Test
	void twoUsersMayImportTheSameFile() throws Exception {
		for (SignedInUser user : List.of(anna, ben)) {
			mvc.perform(importRide(100).with(user(user)).with(csrf())).andExpect(status().is3xxRedirection());
		}
		assertThat(recordings.findAll(ben.id())).hasSize(1);
		assertThat(recordings.findAll(anna.id())).hasSize(2);
	}

	@Test
	void storageIsLimited() throws Exception {
		mvc.perform(importRide(21_000).with(user(ben)).with(csrf())).andExpect(redirectedUrl("/aufzeichnungen"));
		assertThat(recordings.findAll(ben.id())).isEmpty();
	}

	@Test
	void manyTracksDoNotMultiplyTheFile() throws Exception {
		String track = """
			<trk><trkseg><trkpt lat="49" lon="%d"><time>2026-05-01T10:00:00Z</time></trkpt><trkpt lat="49.01" lon="8"/></trkseg></trk>""";
		String file = "<gpx>" + IntStream.range(0, 30).mapToObj(track::formatted).collect(joining()) + " ".repeat(8_000) + "</gpx>";
		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "a.gpx", null, file.getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD").with(user(ben)).with(csrf())).andExpect(status().is3xxRedirection());
		assertThat(recordings.findAll(ben.id())).hasSize(30);
		assertThat(jdbc.sql("select count(gpx) from recording where user_id = :id").param("id", ben.id()).query(Long.class).single()).isZero();
		long id = recordings.findAll(ben.id()).getFirst().id();
		mvc.perform(get("/aufzeichnungen/" + id + "/gpx").with(user(ben))).andExpect(content().string(containsString("<time>2026-05-01T10:00:00Z")));
	}

	@Test
	void nothingIsStoredWithoutSpace() throws Exception {
		jdbc.sql("update recording set gpx = :gpx").param("gpx", randomBytes(21_000)).update();
		mvc.perform(post("/api/tours").with(user(anna)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(TOUR))
			.andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(containsString("voll")));
		assertThat(tours.findAll(anna.id())).hasSize(1);
	}

	/** They can not be compressed. */
	private static byte[] randomBytes(int size) {
		byte[] bytes = new byte[size];
		new Random(1).nextBytes(bytes);
		return bytes;
	}

	/** Without a token, because looking for it among the parameters would read the files. */
	@Test
	void filesOfStrangersAreNotRead() throws Exception {
		mvc.perform(importRide(1)).andExpect(status().isUnauthorized());
		mvc.perform(importRide(1).with(user(anna))).andExpect(status().isForbidden());
	}

	@Test
	void aPageOfAnotherUserCanNotWrite() throws Exception {
		mvc.perform(post("/api/tours").with(user(ben)).with(csrf()).header("X-User", anna.id())
			.contentType(MediaType.APPLICATION_JSON).content(TOUR)).andExpect(status().isPreconditionFailed());
		assertThat(tours.findAll(ben.id())).isEmpty();
		mvc.perform(post("/api/tours").with(user(ben)).with(csrf()).header("X-User", ben.id())
			.contentType(MediaType.APPLICATION_JSON).content(TOUR)).andExpect(status().isOk());
	}

	@Test
	void theLogDoesNotContainCoordinates(CapturedOutput output) throws Exception {
		String waypoint = "{\"lon\": 8.4123, \"lat\": 49.0123, \"label\": \"Zuhause\"}";
		String waypoints = Stream.generate(() -> waypoint).limit(301).collect(joining(","));
		for (String body : List.of(waypoints, waypoint.replace("49.0123", "149.0123"), waypoint.replace("8.4123", "\"8.4123x\""))) {
			mvc.perform(post("/api/routes").with(user(anna)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"mode\": \"A_TO_B\", \"profile\": \"GRAVEL_UNPAVED\", \"waypoints\": [" + body + "]}"))
				.andExpect(status().isBadRequest());
		}
		assertThat(output).doesNotContain("8.4123", "49.0123", "Zuhause");
	}

	private static MockMultipartHttpServletRequestBuilder importRide(int size) {
		String ride = """
			<gpx><trk><name>Runde</name><trkseg><trkpt lat="49" lon="8"><time>2026-05-01T10:00:00Z</time></trkpt>
			<trkpt lat="49.01" lon="8"/></trkseg></trk></gpx>""";
		return multipart("/touren/import").file(new MockMultipartFile("files", "a.gpx", null, (ride + " ".repeat(size)).getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD");
	}

	private MvcResult login(String username, String password, String address) throws Exception {
		return mvc.perform(post("/anmelden").with(csrf()).with(request -> {
			request.setRemoteAddr(address);
			return request;
		}).param("username", username).param("password", password)).andReturn();
	}

	@Test
	void signsInAndOut() throws Exception {
		assertThat(login("ANNA", "falsch", "10.0.0.1").getResponse().getRedirectedUrl()).isEqualTo("/anmelden?fehler");
		assertThat(login("niemand", PASSWORD, "10.0.0.1").getResponse().getRedirectedUrl()).isEqualTo("/anmelden?fehler");
		assertThat(jdbc.sql("select count(*) from spring_session").query(Long.class).single()).isZero();

		Cookie session = login("ANNA", PASSWORD, "10.0.0.1").getResponse().getCookie("SESSION");
		mvc.perform(get("/api/session").cookie(session)).andExpect(jsonPath("$.user").value(anna.id()));
		mvc.perform(get("/touren").cookie(session)).andExpect(content().string(containsString("Annas Tour")));
		assertThat(users.findById(anna.id()).orElseThrow().lastLoginAt()).isNotNull();
		assertThat(jdbc.sql("select encode(attribute_bytes, 'escape') from spring_session_attributes").query(String.class).list())
			.isNotEmpty().noneMatch(attribute -> attribute.contains("$2a$"));

		mvc.perform(post("/abmelden").cookie(session).with(csrf())).andExpect(redirectedUrl("/"));
		mvc.perform(get("/api/session").cookie(session)).andExpect(status().isUnauthorized());
	}

	@Test
	void continuesWithTheRequestedPage() throws Exception {
		Cookie[] requested = mvc.perform(get("/touren/" + tour).accept(MediaType.TEXT_HTML)).andReturn().getResponse().getCookies();
		mvc.perform(post("/anmelden").with(csrf()).cookie(requested).param("username", "anna").param("password", PASSWORD))
			.andExpect(redirectedUrl("http://localhost/touren/" + tour));
	}

	@Test
	void lockedUsersCanNotSignIn() throws Exception {
		jdbc.sql("update app_user set locked = true where id = :id").param("id", anna.id()).update();
		assertThat(login("anna", PASSWORD, "10.0.0.2").getResponse().getRedirectedUrl()).isEqualTo("/anmelden?fehler");
	}

	/** For PostgreSQL this is the same name, for Java it is not. */
	@Test
	void otherSpellingsDoNotGiveNewAttempts() throws Exception {
		users.insert("ini", encoder.encode(PASSWORD), Role.USER);
		for (int i = 0; i < LoginAttempts.MAX_PER_USER; i++) {
			login(i % 2 == 0 ? "ini" : "\u0130ni", "falsch", "10.0.1." + i);
		}
		boolean same = jdbc.sql("select lower('\u0130') = 'i'").query(Boolean.class).single();
		assertThat(login("ini", PASSWORD, "10.0.2.1").getResponse().getRedirectedUrl()).isEqualTo(same ? "/anmelden?gebremst" : "/");
	}

	@Test
	void strangeNamesAreJustUnknown() throws Exception {
		for (String name : List.of("x\0", "x".repeat(10_000), "")) {
			assertThat(login(name, PASSWORD, "10.0.0.5").getResponse().getRedirectedUrl()).isEqualTo("/anmelden?fehler");
		}
	}

	@Test
	void guessingIsSlowedDown() throws Exception {
		for (int i = 0; i < LoginAttempts.MAX_PER_ADDRESS; i++) {
			login("anna" + i, "falsch", "10.0.0.3");
		}
		assertThat(login("anna", PASSWORD, "10.0.0.3").getResponse().getRedirectedUrl()).isEqualTo("/anmelden?gebremst");
		assertThat(login("anna", PASSWORD, "10.0.0.4").getResponse().getRedirectedUrl()).isEqualTo("/");
	}
}
