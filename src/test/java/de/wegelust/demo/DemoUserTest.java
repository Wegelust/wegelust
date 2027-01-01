package de.wegelust.demo;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.RouteMode;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.user.AccountException;
import de.wegelust.user.AccountService;
import de.wegelust.user.DemoAccount;
import de.wegelust.user.Role;
import de.wegelust.user.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "wegelust.demo.password=" + DemoUserTest.PASSWORD)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DemoUserTest {

	static final String PASSWORD = "zum Ausprobieren";
	private static final String GPX = "<gpx><trk><trkseg><trkpt lat=\"49\" lon=\"8\"/><trkpt lat=\"49.01\" lon=\"8\"/></trkseg></trk></gpx>";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private DemoUser demo;
	@Autowired
	private DemoAccount account;
	@Autowired
	private AccountService accounts;
	@Autowired
	private UserRepository users;
	@Autowired
	private TourRepository tours;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private SettingsRepository settings;

	private long id;
	private Cookie session;

	@BeforeEach
	void setUp() throws Exception {
		jdbc.sql("truncate app_user, tour, recording, spring_session cascade").update();
		demo.start();
		id = account.find().orElseThrow();
		session = mvc.perform(post("/anmelden").with(csrf()).param("username", "demo").param("password", PASSWORD))
			.andExpect(redirectedUrl("/")).andReturn().getResponse().getCookie("SESSION");
	}

	private ResultActions perform(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
		return mvc.perform(request.cookie(session).with(csrf()));
	}

	@Test
	void hasToursAndRides() {
		List<TourSummary> all = tours.findAll(id);
		assertThat(all).hasSize(14);
		assertThat(all.getFirst().name()).isEqualTo("Karlsruhe: Turmberg");
		Tour trip = tours.findById(id, all.getLast().id()).orElseThrow();
		assertThat(trip.mode()).isEqualTo(RouteMode.MULTI_DAY);
		assertThat(trip.days()).hasSize(4);
		assertThat(all).filteredOn(tour -> !tours.findById(id, tour.id()).orElseThrow().pois().isEmpty()).hasSizeGreaterThan(8);
		assertThat(recordings.findAll(id)).hasSize(25).allSatisfy(ride -> assertThat(ride.startedAt()).isNotNull());
	}

	@Test
	void everyPageTellsThatOthersSeeEverything() throws Exception {
		for (String path : List.of("/", "/touren", "/import", "/einstellungen", "/konto")) {
			perform(get(path)).andExpect(status().isOk()).andExpect(content().string(containsString("gemeinsames Testkonto")));
		}
		perform(get("/")).andExpect(content().string(containsString("Andere sehen, was du im Testkonto speicherst")));
	}

	@Test
	void canNotUploadAnything() throws Exception {
		perform(multipart("/touren/import").file(new MockMultipartFile("files", "a.gpx", null, GPX.getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD")).andExpect(status().isUnauthorized());
		perform(post("/touren/import").param("types", "RIDDEN")).andExpect(status().isForbidden());
		perform(multipart("/api/import/preview").file(new MockMultipartFile("file", "a.gpx", null, GPX.getBytes())))
			.andExpect(status().isUnauthorized());
		assertThat(recordings.findAll(id)).hasSize(25);
	}

	@Test
	void canNotAddPictures() throws Exception {
		for (String path : List.of("/touren/" + tours.findAll(id).getFirst().id(), "/aufzeichnungen/" + recordings.findAll(id).getFirst().id())) {
			perform(get(path)).andExpect(status().isOk()).andExpect(content().string(not(containsString("pictures__add"))));
			perform(post(path + "/bilder")).andExpect(status().isForbidden());
		}
		assertThat(jdbc.sql("select count(*) from picture").query(Long.class).single()).isZero();
	}

	@Test
	void canNotChangeTheAccount() throws Exception {
		perform(post("/konto/passwort").param("current", PASSWORD).param("password", "ein anderes Passwort").param("repeated", "ein anderes Passwort"))
			.andExpect(status().isForbidden());
		perform(post("/konto/loeschen").param("password", PASSWORD)).andExpect(status().isForbidden());
		perform(post("/passkeys/optionen").param("password", PASSWORD)).andExpect(status().isForbidden());
		perform(post("/passkeys").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
		perform(post("/konto/passkeys/entfernen").param("passkey", "x").param("password", PASSWORD)).andExpect(status().isForbidden());
		assertThatThrownBy(() -> accounts.createPasswordLink(id)).isInstanceOf(AccountException.class);
		perform(get("/verwaltung/nutzer")).andExpect(status().isForbidden());
		perform(get("/konto")).andExpect(status().isOk());
	}

	@Test
	void everythingIsAsBeforeTheNextDay() throws Exception {
		tours.delete(id, tours.findAll(id).getFirst().id());
		tours.rename(id, tours.findAll(id).getFirst().id(), "Hier war ich");
		recordings.delete(id, recordings.findAll(id).getFirst().id());
		perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
			{"pauseMinutes": 9, "climbMinLengthMeters": 800, "climbMinGradientPercent": 4, "roadSpeed": 30, "gravelSpeed": 20, "mtbSpeed": 13}"""))
			.andExpect(status().isOk());

		demo.reset();

		hasToursAndRides();
		assertThat(tours.findAll(id)).noneMatch(tour -> tour.name().equals("Hier war ich"));
		assertThat(settings.get(id)).isEqualTo(Settings.DEFAULTS);
		perform(get("/touren")).andExpect(status().isOk());
	}

	@Test
	void aRestartKeepsWhatIsThereAndTheLock() throws Exception {
		tours.rename(id, tours.findAll(id).getFirst().id(), "Hier war ich");
		accounts.setLocked(id, true);
		demo.start();
		assertThat(account.find()).contains(id);
		assertThat(tours.findAll(id)).anyMatch(tour -> tour.name().equals("Hier war ich"));
		assertThat(users.findById(id).orElseThrow().locked()).isTrue();
	}

	/** The application has to start nevertheless. */
	@Test
	void withoutAValidConfigurationThereIsNone() {
		assertThat(account.create("demo", "x".repeat(73))).isEmpty();
		assertThat(account.create("x".repeat(51), PASSWORD)).isEmpty();
		assertThat(account.find()).isEmpty();
	}

	@Test
	void theConfigurationDecidesAboutNameAndPassword() throws Exception {
		assertThat(account.create("demo", "ein neues")).isEmpty();
		perform(get("/api/session")).andExpect(status().isUnauthorized());
		mvc.perform(post("/anmelden").with(csrf()).param("username", "demo").param("password", "ein neues")).andExpect(redirectedUrl("/"));

		long anna = users.insert("anna", "", Role.USER);
		assertThat(account.create("anna", "ein neues")).isEmpty();
		assertThat(users.findById(anna).orElseThrow().role()).isEqualTo(Role.USER);
		assertThat(account.find()).isEmpty();
		assertThat(tours.findAll(id)).isEmpty();
	}
}
