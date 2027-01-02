package de.wegelust.demo;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteFollower;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.tour.PlannedTour;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.user.AccountException;
import de.wegelust.user.AccountService;
import de.wegelust.user.DemoAccount;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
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
	private PasswordEncoder encoder;
	@Autowired
	private TourRepository tours;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private SettingsRepository settings;

	@MockitoBean
	private RoutingProvider routing;
	@MockitoSpyBean
	private RouteFollower follower;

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
	void theButtonOnTheLandingPageNeedsNoPassword() throws Exception {
		mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(containsString("Demo ausprobieren")));
		mvc.perform(post("/demo")).andExpect(status().isForbidden());
		session = mvc.perform(post("/demo").with(csrf())).andExpect(redirectedUrl("/")).andReturn().getResponse().getCookie("SESSION");
		perform(get("/")).andExpect(status().isOk()).andExpect(content().string(containsString("data-view=\"planner\"")));
		perform(get("/api/session")).andExpect(status().isOk());
		mvc.perform(get("/datenschutz")).andExpect(content().string(containsString("Alle Besucher teilen sich ein Konto")));
	}

	/** Scripts and search engines could start many of them. */
	@Test
	void sessionsEndAfterAFewHours() throws Exception {
		mvc.perform(post("/demo").with(csrf())).andExpect(redirectedUrl("/"));
		assertThat(jdbc.sql("select max_inactive_interval from spring_session where principal_name = 'demo'").query(Integer.class).list())
			.containsExactly(4 * 60 * 60, 4 * 60 * 60);

		users.insert("anna", encoder.encode(PASSWORD), Role.USER);
		mvc.perform(post("/anmelden").with(csrf()).param("username", "anna").param("password", PASSWORD)).andExpect(redirectedUrl("/"));
		assertThat(jdbc.sql("select max_inactive_interval from spring_session where principal_name = 'anna'").query(Integer.class).single())
			.isNotEqualTo(4 * 60 * 60);
	}

	@Test
	void aLockedDemoIsNotOffered() throws Exception {
		accounts.setLocked(id, true);
		mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(not(containsString("Demo ausprobieren"))));
		mvc.perform(post("/demo").with(csrf())).andExpect(redirectedUrl("/anmelden?demo"));
		mvc.perform(get("/anmelden?demo")).andExpect(content().string(containsString("Die Demo ist gerade nicht verfügbar")));
	}

	@Test
	void theButtonDoesNotSignOutSomebodyElse() throws Exception {
		SignedInUser anna = new SignedInUser(users.insert("anna", "", Role.USER), "anna", Role.USER, false, null);
		MvcResult result = mvc.perform(post("/demo").with(user(anna)).with(csrf())).andExpect(redirectedUrl("/")).andReturn();
		assertThat(result.getResponse().getCookie("SESSION")).isNull();
	}

	@Test
	void canOnlyLookAtTripsOfSeveralDays() throws Exception {
		perform(get("/")).andExpect(content().string(matchesPattern("(?s).*value=\"MULTI_DAY\"[^>]* disabled=.*")));
		String trip = "/touren/" + tours.findAll(id).getLast().id();
		perform(get(trip)).andExpect(status().isOk()).andExpect(content().string(not(containsString(trip + "/bearbeiten"))));
		perform(get(trip + "/bearbeiten")).andExpect(redirectedUrl(trip));
		perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content("""
			{"name": "Reise", "mode": "MULTI_DAY", "profile": "ROAD_QUIET", "pois": [], "waypointPois": [],
			 "waypoints": [{"lon": 8, "lat": 49}, {"lon": 8.1, "lat": 49}]}""")).andExpect(status().isForbidden());
		perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content("""
			{"start": {"lon": 8, "lat": 49}, "destination": {"lon": 9, "lat": 48}, "profile": "ROAD_QUIET", "days": 3, "restDays": 0,
			 "limits": {"distanceMeters": 80000, "ascentMeters": 1000}, "lodging": {"types": ["HOTEL"], "maxDistanceMeters": 2000}}"""))
			.andExpect(status().isForbidden());

		SignedInUser anna = new SignedInUser(users.insert("anna", "", Role.USER), "anna", Role.USER, false, null);
		mvc.perform(get("/").with(user(anna))).andExpect(content().string(not(matchesPattern("(?s).*value=\"MULTI_DAY\"[^>]* disabled=.*"))));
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
	void everythingIsAsBeforeAfterAnHour() throws Exception {
		long prepared = tours.findAll(id).getFirst().id();
		perform(put("/api/tours/" + prepared).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
		long own = storeOwnTour();
		perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
			{"pauseMinutes": 9, "climbMinLengthMeters": 800, "climbMinGradientPercent": 4, "roadSpeed": 30, "gravelSpeed": 20, "mtbSpeed": 13}"""))
			.andExpect(status().isOk());

		demo.clean();

		hasToursAndRides();
		assertThat(tours.findById(id, own)).isEmpty();
		// links to it still work
		assertThat(tours.findById(id, prepared)).isPresent();
		assertThat(settings.get(id)).isEqualTo(Settings.DEFAULTS);
		perform(get("/touren")).andExpect(status().isOk());
	}

	@Test
	void aRestartKeepsTheLockAndReplacesTheData() throws Exception {
		storeOwnTour();
		accounts.setLocked(id, true);
		demo.start();
		assertThat(account.find()).contains(id);
		hasToursAndRides();
		assertThat(users.findById(id).orElseThrow().locked()).isTrue();
	}

	@Test
	void whatIsPreparedCanNotBeChanged() throws Exception {
		long tour = tours.findAll(id).getFirst().id();
		long ride = recordings.findAll(id).getFirst().id();
		for (String path : List.of("/touren/" + tour, "/aufzeichnungen/" + ride)) {
			perform(get(path)).andExpect(status().isOk()).andExpect(content().string(not(containsString("data-tour-edit"))));
			perform(post(path + "/details").param("name", "Hier war ich").param("bike", "ROAD")).andExpect(status().isForbidden());
			perform(post(path + "/delete")).andExpect(status().isForbidden());
		}
		hasToursAndRides();
	}

	@Test
	void ownToursCanBeChanged() throws Exception {
		String path = "/touren/" + storeOwnTour();
		perform(get(path)).andExpect(status().isOk()).andExpect(content().string(containsString("data-tour-edit")));
		perform(post(path + "/details").param("name", "Hier war ich")).andExpect(redirectedUrl(path));
		perform(post(path + "/delete")).andExpect(redirectedUrl("/touren"));
		hasToursAndRides();
	}

	@Test
	void changingAPreparedTourCreatesAnotherOne() throws Exception {
		when(routing.route(any(), any(), any())).thenAnswer(call -> new RoutingProvider.Leg(List.of(call.getArgument(0), call.getArgument(1)), 10));
		long prepared = tours.findAll(id).getFirst().id();
		String body = """
			{"name": "Meine", "mode": "A_TO_B", "profile": "ROAD_QUIET", "pois": [], "waypointPois": [],
			 "waypoints": [{"lon": 8, "lat": 49}, {"lon": 8.1, "lat": 49}]}""";

		perform(put("/api/tours/" + prepared).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());

		assertThat(tours.findById(id, prepared).orElseThrow().name()).isEqualTo("Karlsruhe: Turmberg");
		long created = tours.findAll(id).stream().filter(tour -> tour.name().equals("Meine")).findAny().orElseThrow().id();
		perform(put("/api/tours/" + created).contentType(MediaType.APPLICATION_JSON).content(body.replace("Meine", "Andere"))).andExpect(status().isOk());
		assertThat(tours.findAll(id)).hasSize(15);
		assertThat(tours.findById(id, created).orElseThrow().name()).isEqualTo("Andere");
	}

	@Test
	void placesOfPreparedToursStayAsTheyAre() {
		Tour remembers = prepared(tour -> !tour.pois().isEmpty());
		Tour leadsTo = prepared(tour -> !tour.waypointPois().isEmpty());
		RememberedPoi own = changed(new RememberedPoi("node/own", PoiType.BAKERY, null, null, null, false, false, 8, 49));

		storeOwnTour(List.of(changed(remembers.pois().getFirst()), changed(leadsTo.waypointPois().getFirst()), own));
		long id = storeOwnTour(List.of(changed(own)));

		assertThat(tours.findById(this.id, remembers.id())).contains(remembers);
		assertThat(tours.findById(this.id, leadsTo.id())).contains(leadsTo);
		assertThat(tours.findById(this.id, id).orElseThrow().pois()).containsExactly(changed(own));
		demo.clean();
		assertThat(tours.findById(this.id, remembers.id())).contains(remembers);
	}

	private Tour prepared(Predicate<Tour> condition) {
		return tours.findAll(id).stream().map(summary -> tours.findById(id, summary.id()).orElseThrow()).filter(condition).findFirst().orElseThrow();
	}

	private static RememberedPoi changed(RememberedPoi poi) {
		return new RememberedPoi(poi.id(), PoiType.HOTEL, "Anders " + poi.name(), "24/7", "https://anders.example", true, true, 1, 2);
	}

	@Test
	void newRoutesAlongARideUseTheShareOfTheDemo() throws Exception {
		when(routing.route(any(), any(), any())).thenAnswer(call -> new RoutingProvider.Leg(List.of(call.getArgument(0), call.getArgument(1)), 10));

		perform(post("/api/recordings/" + recordings.findAll(id).getFirst().id() + "/draft")).andExpect(status().isOk());

		verify(follower).follow(any(), any(), eq(true));
	}

	/** As a visitor would do it, without calculating the route. */
	private long storeOwnTour() {
		return storeOwnTour(prepared(tour -> tour.mode() == RouteMode.ROUND_TRIP).pois());
	}

	private long storeOwnTour(List<RememberedPoi> pois) {
		Tour tour = prepared(other -> other.mode() == RouteMode.ROUND_TRIP);
		return tours.insert(id, new PlannedTour("Eigene", tour.mode(), Objects.requireNonNull(tour.profile()), tour.waypoints(), pois,
			tour.waypointPois(), null, null, new Route(tour.coordinates(), tour.distanceMeters(), tour.ascentMeters(), List.of(), List.of(), List.of())));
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
