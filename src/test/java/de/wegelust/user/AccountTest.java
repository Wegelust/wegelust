package de.wegelust.user;

import de.wegelust.geo.Coordinate;
import de.wegelust.recording.NewRecording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.TestcontainersConfiguration;
import de.wegelust.tour.TourRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The life of an account, from the invitation until it is deleted. */
@SpringBootTest(properties = "wegelust.base-url=https://wegelust.example")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class AccountTest {

	private static final String PASSWORD = "ein langes Passwort";
	private static final String OTHER_PASSWORD = "noch ein langes Passwort";
	private static final List<Coordinate> LINE = List.of(new Coordinate(8, 49, 100.0), new Coordinate(8, 49.1, 120.0));
	private static final Pattern LINK = Pattern.compile("https://wegelust\\.example(/(einladung|passwort)/[\\w-]{43})");
	private static final AtomicInteger ADDRESSES = new AtomicInteger();

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private AccountService accounts;
	@Autowired
	private Passkeys passkeys;
	@Autowired
	private FirstAdmin firstAdmin;
	@Autowired
	private TourRepository tours;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private PasswordEncoder encoder;

	/** Each test comes from another one, because failed attempts are counted. */
	private final String address = "10.1.0." + ADDRESSES.incrementAndGet();
	private long anna;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, one_time_link, tour, recording, spring_session cascade").update();
		anna = users.insert("anna", encoder.encode(PASSWORD), Role.USER);
	}

	private ResultActions perform(MockHttpServletRequestBuilder request, Cookie... session) throws Exception {
		if (session.length > 0) {
			request.cookie(session);
		}
		return mvc.perform(request.with(csrf()).with(servletRequest -> {
			servletRequest.setRemoteAddr(address);
			return servletRequest;
		}));
	}

	private ResultActions login(String username, String password) throws Exception {
		return perform(post("/anmelden").param("username", username).param("password", password));
	}

	private Cookie session(String username, String password) throws Exception {
		return login(username, password).andReturn().getResponse().getCookie("SESSION");
	}

	private static MockHttpServletRequestBuilder accept(String path, String username, String password) {
		return post(path).param("username", username).param("password", password).param("repeated", password);
	}

	private static String path(String url) {
		Matcher matcher = LINK.matcher(url);
		assertThat(matcher.find()).as(url).isTrue();
		return matcher.group(1);
	}

	/** As if it had been created with a browser. */
	private void addPasskey(String username, String id) {
		jdbc.sql("insert into user_entities (id, name, display_name) values (md5(:name), :name, :name) on conflict do nothing")
			.param("name", username).update();
		jdbc.sql("""
				insert into user_credentials (credential_id, user_entity_user_id, public_key, signature_count, uv_initialized,
				  backup_eligible, authenticator_transports, public_key_credential_type, backup_state, created, last_used, label)
				values (:id, (select id from user_entities where name = :name), '\\x00', 0, true, true, '', 'public-key', true, now(), now(), 'Laptop')""")
			.param("id", id).param("name", username).update();
	}

	@Test
	void theFirstAdminComesFromTheLog(CapturedOutput output) throws Exception {
		firstAdmin.invite();
		String first = path(output.getAll().substring(output.getAll().lastIndexOf("There is no admin")));
		firstAdmin.invite();
		String second = path(output.getAll().substring(output.getAll().lastIndexOf("There is no admin")));

		perform(get(first)).andExpect(content().string(containsString("gilt nicht mehr")));
		perform(accept(second, "chefin", PASSWORD)).andExpect(redirectedUrl("/anmelden?willkommen"));
		assertThat(users.findByName("chefin").orElseThrow().role()).isEqualTo(Role.ADMIN);

		int before = output.getAll().length();
		firstAdmin.invite();
		assertThat(output.getAll().substring(before)).doesNotContain("https://wegelust.example");
	}

	@Test
	void anInvitationWorksOnce() throws Exception {
		String url = accounts.invite("Ben aus dem Verein", false);
		String path = path(url);
		assertThat(jdbc.sql("select encode(token_hash, 'hex') || note from one_time_link").query(String.class).single())
			.doesNotContain(path.substring(path.lastIndexOf('/') + 1));

		// a messenger looks at it first
		perform(get(path)).andExpect(status().isOk()).andExpect(header().string("Referrer-Policy", "no-referrer"))
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(content().string(not(containsString("src=\"http"))));
		perform(accept(path, "ANNA", PASSWORD)).andExpect(content().string(containsString("schon vergeben")));
		perform(accept(path, "b/n", PASSWORD)).andExpect(content().string(containsString("Buchstaben")));
		perform(accept(path, "ben", "zu kurz")).andExpect(content().string(containsString("mindestens 12")));
		perform(accept(path, "ben", "ä".repeat(40))).andExpect(content().string(containsString("zu lang")));
		perform(accept(path, "ben", PASSWORD).param("role", "ADMIN")).andExpect(redirectedUrl("/anmelden?willkommen"));
		perform(accept(path, "eve", PASSWORD)).andExpect(content().string(containsString("gilt nicht mehr")));

		User ben = users.findByName("ben").orElseThrow();
		assertThat(ben.role()).isEqualTo(Role.USER);
		assertThat(users.findByName("eve")).isEmpty();
		assertThat(accounts.usedInvitations()).singleElement().satisfies(link -> {
			assertThat(link.userId()).isEqualTo(ben.id());
			assertThat(link.note()).isEqualTo("Ben aus dem Verein");
		});
		login("ben", PASSWORD).andExpect(redirectedUrl("/"));
	}

	@Test
	void onlyOneOfManyGetsTheInvitation() throws Exception {
		String token = path(accounts.invite("Ben", false)).replaceFirst(".*/", "");
		AtomicInteger accepted = new AtomicInteger();
		try (ExecutorService threads = Executors.newFixedThreadPool(5)) {
			List<Callable<Object>> attempts = IntStream.range(0, 5).<Callable<Object>>mapToObj(i -> () -> {
				accounts.acceptInvitation(token, "ben" + i, PASSWORD, PASSWORD);
				return accepted.incrementAndGet();
			}).toList();
			for (Future<Object> attempt : threads.invokeAll(attempts)) {
				assertThat(attempt.isDone()).isTrue();
			}
		}
		assertThat(accepted).hasValue(1);
		assertThat(users.findAll()).hasSize(2);
	}

	@Test
	void invitationsExpireAndCanBeRevoked() throws Exception {
		String expired = path(accounts.invite("Ben", false));
		jdbc.sql("update one_time_link set expires_at = now()").update();
		perform(accept(expired, "ben", PASSWORD)).andExpect(content().string(containsString("gilt nicht mehr")));

		String revoked = path(accounts.invite("Eve", false));
		accounts.openInvitations().forEach(link -> accounts.revokeInvitation(link.id()));
		perform(accept(revoked, "eve", PASSWORD)).andExpect(content().string(containsString("gilt nicht mehr")));
		// a link of one kind is not one of the other
		String invitation = path(accounts.invite("Eve", false));
		perform(get(invitation.replace("einladung", "passwort"))).andExpect(content().string(containsString("gilt nicht mehr")));
	}

	@Test
	void aLinkForANewPasswordEndsAllSessions() throws Exception {
		Cookie session = session("anna", PASSWORD);
		String replaced = path(accounts.createPasswordLink(anna));
		String path = path(accounts.createPasswordLink("Anna"));
		perform(get(replaced)).andExpect(content().string(containsString("gilt nicht mehr")));
		perform(get(path)).andExpect(content().string(containsString("anna")));
		perform(get("/touren"), session).andExpect(status().isOk());

		perform(accept(path, "", OTHER_PASSWORD)).andExpect(redirectedUrl("/anmelden?geaendert"));
		perform(get("/api/session"), session).andExpect(status().isUnauthorized());
		perform(accept(path, "", PASSWORD)).andExpect(content().string(containsString("gilt nicht mehr")));
		login("anna", PASSWORD).andExpect(redirectedUrl("/anmelden?fehler"));
		login("anna", OTHER_PASSWORD).andExpect(redirectedUrl("/"));
	}

	@Test
	void changesThePassword() throws Exception {
		Cookie session = session("anna", PASSWORD);
		Cookie otherDevice = session("anna", PASSWORD);
		perform(post("/konto/passwort").param("current", "falsch").param("password", OTHER_PASSWORD).param("repeated", OTHER_PASSWORD), session)
			.andExpect(content().string(containsString("stimmt nicht")));
		perform(post("/konto/passwort").param("current", PASSWORD).param("password", OTHER_PASSWORD).param("repeated", "x"), session)
			.andExpect(content().string(containsString("verschieden")));
		perform(get("/touren"), otherDevice).andExpect(status().isOk());

		perform(post("/konto/passwort").param("current", PASSWORD).param("password", OTHER_PASSWORD).param("repeated", OTHER_PASSWORD), session)
			.andExpect(redirectedUrl("/konto?passwort"));
		perform(get("/konto"), session).andExpect(status().isOk());
		perform(get("/api/session"), otherDevice).andExpect(status().isUnauthorized());
		login("anna", OTHER_PASSWORD).andExpect(redirectedUrl("/"));
	}

	@Test
	void theAccountIsAPageOfTheSettings() throws Exception {
		Cookie session = session("anna", PASSWORD);
		perform(get("/konto"), session).andExpect(content().string(containsString("data-view=\"account\"")))
			.andExpect(content().string(containsString("href=\"/konto\" aria-current=\"page\"")))
			.andExpect(content().string(containsString("Neues Passwort")));
		// browsers would fill in passwords where nobody sees it
		perform(get("/einstellungen"), session).andExpect(content().string(not(containsString("type=\"password\""))));
	}

	@Test
	void anOpenBrowserDoesNotHelpGuessing() throws Exception {
		Cookie session = session("anna", PASSWORD);
		for (int i = 0; i < LoginAttempts.MAX_PER_ADDRESS; i++) {
			perform(post("/konto/loeschen").param("password", "falsch" + i), session).andExpect(status().isOk());
		}
		perform(post("/konto/loeschen").param("password", PASSWORD), session)
			.andExpect(content().string(containsString("Zu viele Versuche")));
		assertThat(users.findByName("anna")).isPresent();
	}

	@Test
	void deletesEverything() throws Exception {
		long ben = users.insert("ben", "", Role.USER);
		for (long user : List.of(anna, ben)) {
			tours.insertImported(user, "Tour", Bike.ROAD, List.of(), LINE, 1, 0, "hash");
			recordings.insert(user, new NewRecording("Fahrt", Bike.ROAD, Instant.now(), LINE, List.of(), 1, 0, null, null, null, "hash"));
		}
		addPasskey("ben", "aaaa");
		Cookie session = session("anna", PASSWORD);
		Cookie otherDevice = session("anna", PASSWORD);
		perform(post("/konto/loeschen").param("password", PASSWORD), session).andExpect(redirectedUrl("/anmelden?geloescht"));
		perform(get("/api/session"), session).andExpect(status().isUnauthorized());
		perform(get("/api/session"), otherDevice).andExpect(status().isUnauthorized());
		for (String table : List.of("tour", "recording", "settings", "trip_form")) {
			assertThat(jdbc.sql("select user_id from " + table).query(Long.class).list()).as(table).containsExactly(ben);
		}
		accounts.delete(ben);
		assertThat(jdbc.sql("select count(*) from user_credentials").query(Long.class).single()).isZero();
	}

	@Test
	void lockingEndsAllSessions() throws Exception {
		Cookie session = session("anna", PASSWORD);
		accounts.setLocked(anna, true);
		perform(get("/api/session"), session).andExpect(status().isUnauthorized());
		login("anna", PASSWORD).andExpect(redirectedUrl("/anmelden?fehler"));
		accounts.setLocked(anna, false);
		login("anna", PASSWORD).andExpect(redirectedUrl("/"));
	}

	@Test
	void thereIsAlwaysAnAdmin() {
		long admin = users.insert("chefin", "", Role.ADMIN);
		assertThatThrownBy(() -> accounts.delete(admin)).isInstanceOf(AccountException.class);
		assertThatThrownBy(() -> accounts.setLocked(admin, true)).isInstanceOf(AccountException.class);
		long other = users.insert("chef", "", Role.ADMIN);
		accounts.setLocked(other, true);
		assertThatThrownBy(() -> accounts.delete(admin)).isInstanceOf(AccountException.class);
		accounts.setLocked(other, false);
		accounts.delete(admin);
		assertThat(users.findById(other)).isPresent();
	}

	@Test
	void theAccountsForDevelopmentDoNotExistWithoutTheProfile() throws Exception {
		perform(get("/anmelden")).andExpect(content().string(not(containsString("Als Admin anmelden"))));
		login(DevAccounts.ADMIN, DevAccounts.PASSWORD).andExpect(redirectedUrl("/anmelden?fehler"));
	}

	@Test
	void anAdminNeedsAPasskey() throws Exception {
		users.insert("chefin", encoder.encode(PASSWORD), Role.ADMIN);
		login("chefin", PASSWORD).andExpect(redirectedUrl("/anmelden/einrichten"));
		assertThat(users.findByName("chefin").orElseThrow().lastLoginAt()).isNull();
		Cookie session = session("chefin", PASSWORD);
		perform(get("/"), session).andExpect(redirectedUrl("/anmelden/einrichten"));
		perform(get("/verwaltung/nutzer"), session).andExpect(redirectedUrl("/anmelden/einrichten"));
		perform(get("/api/session"), session).andExpect(status().isUnauthorized());
		perform(get("/anmelden/einrichten"), session).andExpect(status().isOk());
		perform(post("/passkeys/optionen"), session).andExpect(status().isOk())
			.andExpect(content().string(containsString("\"userVerification\":\"required\"")));
		perform(post("/passkeys").contentType(MediaType.APPLICATION_JSON).content("{}"), session).andExpect(status().isUnprocessableContent());

		// with an existing one no other can be added before it is used
		addPasskey("chefin", "aaaa");
		login("chefin", PASSWORD).andExpect(redirectedUrl("/anmelden/passkey"));
		Cookie next = session("chefin", PASSWORD);
		perform(post("/passkeys/optionen"), next).andExpect(redirectedUrl("/anmelden/passkey"));
		perform(get("/anmelden/passkey"), next).andExpect(status().isOk());
		perform(post("/anmelden/passkey/optionen"), next).andExpect(status().isOk())
			.andExpect(content().string(containsString("\"rpId\":\"wegelust.example\"")));
		perform(post("/anmelden/passkey").contentType(MediaType.APPLICATION_JSON).content("{}"), next).andExpect(status().isUnprocessableContent());
		perform(get("/"), next).andExpect(redirectedUrl("/anmelden/passkey"));
	}

	/** The first session knew that there was none, meanwhile there is one. */
	@Test
	void anUnfinishedSetUpDoesNotReplaceAPasskey() throws Exception {
		users.insert("chefin", encoder.encode(PASSWORD), Role.ADMIN);
		Cookie session = session("chefin", PASSWORD);
		addPasskey("chefin", "aaaa");
		perform(post("/passkeys/optionen"), session).andExpect(status().isUnprocessableContent());
	}

	/** The options for the passkey of an admin must not be answered by somebody else who has signed in since then. */
	@Test
	void aPasskeyIsOnlyForWhoeverHasAskedForIt(CapturedOutput output) throws Exception {
		users.insert("chefin", encoder.encode(PASSWORD), Role.ADMIN);
		Cookie admin = session("chefin", PASSWORD);
		perform(post("/passkeys/optionen"), admin).andExpect(status().isOk());
		Cookie sameSession = perform(post("/anmelden").param("username", "anna").param("password", PASSWORD), admin)
			.andExpect(redirectedUrl("/")).andReturn().getResponse().getCookie("SESSION");
		perform(post("/passkeys").contentType(MediaType.APPLICATION_JSON).content("{}"), sameSession)
			.andExpect(status().isUnprocessableContent());
		assertThat(output).contains("options belong to somebody else");
	}

	/** Locked while the password was being checked, so the session did not exist yet when all were ended. */
	@Test
	void aLateSessionOfALockedUserEnds() throws Exception {
		Cookie session = session("anna", PASSWORD);
		jdbc.sql("update app_user set locked = true where id = :id").param("id", anna).update();
		perform(get("/api/session"), session).andExpect(status().isUnauthorized());
		jdbc.sql("update app_user set locked = false").update();
		perform(get("/api/session"), session).andExpect(status().isUnauthorized());

		Cookie other = session("anna", PASSWORD);
		users.setPassword(anna, encoder.encode(OTHER_PASSWORD));
		perform(get("/touren").accept(MediaType.TEXT_HTML), other).andExpect(redirectedUrl("/anmelden"));
	}

	@Test
	void doesNotReturnToTheStepsOfSigningIn() throws Exception {
		Cookie[] cookies = perform(get("/anmelden/passkey").accept(MediaType.TEXT_HTML)).andExpect(redirectedUrl("/anmelden"))
			.andReturn().getResponse().getCookies();
		perform(post("/anmelden").param("username", "anna").param("password", PASSWORD), cookies).andExpect(redirectedUrl("/"));
	}

	@Test
	void passkeysAreVoluntaryForOthers() throws Exception {
		Cookie session = session("anna", PASSWORD);
		perform(post("/passkeys/optionen").param("password", "falsch"), session).andExpect(status().isUnprocessableContent());
		perform(post("/passkeys/optionen").param("password", PASSWORD), session).andExpect(status().isOk());
		addPasskey("anna", "aaaa");
		login("anna", PASSWORD).andExpect(redirectedUrl("/anmelden/passkey"));

		addPasskey("ben", "bbbb", users.insert("ben", "", Role.USER));
		perform(post("/konto/passkeys/entfernen").param("passkey", "bbbb").param("password", PASSWORD), session);
		assertThat(passkeys.find("ben")).hasSize(1);
		perform(post("/konto/passkeys/entfernen").param("passkey", "aaaa").param("password", PASSWORD), session)
			.andExpect(redirectedUrl("/konto?passkey"));
		login("anna", PASSWORD).andExpect(redirectedUrl("/"));
	}

	private void addPasskey(String username, String id, long user) {
		assertThat(users.findById(user)).isPresent();
		addPasskey(username, id);
	}

	@Test
	void anAdminKeepsOnePasskey() {
		users.insert("chefin", "", Role.ADMIN);
		addPasskey("chefin", "aaaa");
		addPasskey("chefin", "bbbb");
		passkeys.remove("chefin", "aaaa", true);
		assertThatThrownBy(() -> passkeys.remove("chefin", "bbbb", true)).isInstanceOf(AccountException.class);
		assertThat(passkeys.find("chefin")).hasSize(1);
	}

	@Test
	void exportsTheirOwnData() throws Exception {
		tours.insertImported(anna, "Runde: A/B", Bike.ROAD, List.of(), LINE, 1, 0, "hash");
		recordings.insert(anna, new NewRecording("Fahrt", Bike.ROAD, Instant.now(), LINE, List.of(), 1, 0, null,
			"<gpx>original</gpx>".getBytes(StandardCharsets.UTF_8), null, "hash"));
		tours.insertImported(users.insert("ben", "", Role.USER), "Geheim", Bike.ROAD, List.of(), LINE, 1, 0, "hash");

		Map<String, String> files = unzip(perform(get("/konto/export"), session("anna", PASSWORD))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
		assertThat(files.keySet().stream().map(name -> name.replaceAll("\\d+ ", ""))).containsExactly(
			"aufzeichnungen.json", "aufzeichnungen/Fahrt.gpx", "einstellungen-karte.json", "einstellungen-wetter.json", "einstellungen.json",
			"gemerkt.json", "konto.json", "touren/Runde_ A_B.gpx", "touren/Runde_ A_B.json");
		assertThat(files.values()).anyMatch("<gpx>original</gpx>"::equals).noneMatch(content -> content.contains("Geheim"));
	}

	/** An emoji takes two characters, half of one can not be written into a ZIP file. */
	@Test
	void exportsLongNames() throws Exception {
		tours.insertImported(anna, "x".repeat(79) + "\uD83D\uDEB2 und mehr", Bike.ROAD, List.of(), LINE, 1, 0, "hash");
		Map<String, String> files = unzip(perform(get("/konto/export"), session("anna", PASSWORD))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
		assertThat(files.keySet()).anyMatch(name -> name.endsWith("x\uD83D\uDEB2.gpx"));
	}

	private static Map<String, String> unzip(byte[] content) throws IOException {
		Map<String, String> files = new TreeMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				files.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
			}
		}
		return files;
	}
}
