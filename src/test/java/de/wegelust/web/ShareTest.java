package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.NewRecording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.share.HiddenAreas;
import de.wegelust.share.Share;
import de.wegelust.share.ShareRepository;
import de.wegelust.tour.TourRepository;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Public links to tours and rides. */
@SpringBootTest(properties = "wegelust.base-url=https://wegelust.example/")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ShareTest {

	/** About 11 km to the north. */
	private static final List<Coordinate> LINE = IntStream.rangeClosed(0, 100)
		.mapToObj(i -> new Coordinate(8, 49 + i * 0.001, 100.0 + i)).toList();
	private static final Instant START = Instant.parse("2026-05-01T04:17:00Z");
	private static final List<Instant> TIMES = IntStream.rangeClosed(0, 100).mapToObj(i -> START.plusSeconds(i * 20L)).toList();
	private static final RememberedPoi HOME = new RememberedPoi("node/1", PoiType.OTHER, "Annas Zuhause", null, null, false, false, 8.0005, 49);
	private static final RememberedPoi BAKERY = new RememberedPoi("node/2", PoiType.BAKERY, "Dorfbäcker", null, null, false, false, 8.0005, 49.05);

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
	private ShareRepository shares;
	@Autowired
	private HiddenAreas hidden;

	private SignedInUser anna;
	private long tour;
	private long ride;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording, spring_session cascade").update();
		anna = new SignedInUser(users.insert("Anna-Privat", "", Role.USER), "Anna-Privat", Role.USER, false, null);
		tour = tours.insertImported(anna.id(), "Zur Burg", Bike.ROAD, List.of(HOME, BAKERY), LINE, 11_100, 100, "hash").orElseThrow();
		ride = recordings.insert(anna.id(), new NewRecording("Frühe Runde", Bike.GRAVEL, START, LINE, TIMES, 11_100, 100,
			null, "<gpx><hr>171</hr></gpx>".getBytes(StandardCharsets.UTF_8), null, "hash")).orElseThrow();
	}

	private String send(String path, String... options) throws Exception {
		var request = post(path).with(user(anna)).with(csrf());
		for (String option : options) {
			request.param(option, "true");
		}
		return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	private String share(Share.Target target, String... options) throws Exception {
		send(target.path() + "/teilen", options);
		return shares.find(anna.id(), target).orElseThrow().path();
	}

	private int insertPicture(double lat) {
		return jdbc.sql("""
				insert into picture (user_id, recording_id, source, content_hash, content, thumbnail, width, height, title, lon, lat, taken_at)
				values (:user, :ride, 'UPLOAD', :hash, '\\x01', '\\x02', 4, 3, 'Aussicht', 8.0, :lat, now()) returning id""")
			.param("user", anna.id()).param("ride", ride).param("hash", "h" + lat).param("lat", lat).query(Integer.class).single();
	}

	@Test
	void nothingIsPublicUntilItIsShared() throws Exception {
		mvc.perform(get("/touren/" + tour).with(user(anna))).andExpect(content().string(containsString("Nur du")));
		mvc.perform(get("/touren/" + tour + "/teilen").with(user(anna))).andExpect(status().isOk())
			.andExpect(content().string(containsString("Link erstellen")))
			// everything is hidden unless the owner decides otherwise
			.andExpect(content().string(not(containsString("checked"))))
			.andExpect(content().string(matchesPattern("(?s).*name=\"showStart\".*name=\"showEnd\".*name=\"showPictures\".*")))
			.andExpect(content().string(not(containsString("/geteilt/"))));
		assertThat(shares.find(anna.id(), Share.Target.tour(tour))).isEmpty();
	}

	@Test
	void everybodyWithTheLinkSeesTheTour() throws Exception {
		String path = share(Share.Target.tour(tour), "showPictures");

		mvc.perform(get("/touren/" + tour + "/teilen").with(user(anna)))
			.andExpect(content().string(containsString("https://wegelust.example" + path)));
		mvc.perform(get("/touren/" + tour).with(user(anna))).andExpect(content().string(containsString("Öffentlicher Link")));
		// those of the requests of the owner
		jdbc.sql("truncate spring_session cascade").update();
		MockHttpServletResponse page = mvc.perform(get(path)).andExpect(status().isOk())
			.andExpect(header().string("Referrer-Policy", "no-referrer"))
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(header().string("X-Robots-Tag", containsString("noindex"))).andReturn().getResponse();
		assertThat(page.getContentAsString()).contains("Zur Burg", "<meta property=\"og:title\" content=\"Zur Burg\">")
			.doesNotContain("Anna-Privat", "/touren/" + tour, "data-user", "arcgis");
		assertThat(page.getContentAsString()).containsPattern("<details[^>]*id=\"tour-surfaces\"[^>]*open=\"open\"")
			.containsOnlyOnce("open=\"open\"");
		assertThat(page.getCookies()).isEmpty();
		assertThat(jdbc.sql("select count(*) from spring_session").query(Integer.class).single()).isZero();
		mvc.perform(get("/touren/" + tour).with(user(anna))).andExpect(content().string(not(containsString("open=\"open\""))));
	}

	@Test
	void hiddenPartsAreNowhere() throws Exception {
		String path = share(Share.Target.tour(tour), "showPictures");

		mvc.perform(get(path + "/daten")).andExpect(status().isOk())
			.andExpect(jsonPath("$.coordinates[0][1]").value(greaterThan(49.0044)))
			.andExpect(jsonPath("$.coordinates[-1][1]").value(lessThan(49.0956)))
			.andExpect(jsonPath("$.distanceMeters").value(lessThan(10_101.0)))
			.andExpect(jsonPath("$.places", hasSize(1)))
			.andExpect(jsonPath("$.places[0].name").value("Dorfbäcker"));
		String gpx = mvc.perform(get(path + "/gpx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(gpx).contains("<trkpt", "<ele>").doesNotContain("lat=\"49.0\"", "lat=\"49.1\"", "<wpt", "Zuhause", "Dorfbäcker");
	}

	@Test
	void startAndEndCanBeHiddenOnTheirOwn() throws Exception {
		String path = share(Share.Target.tour(tour), "showStart", "showPictures");
		mvc.perform(get(path + "/daten")).andExpect(jsonPath("$.coordinates[0][1]").value(49.0))
			.andExpect(jsonPath("$.startHidden").value(false)).andExpect(jsonPath("$.endHidden").value(true))
			.andExpect(jsonPath("$.coordinates[-1][1]").value(lessThan(49.0956)));

		// the link stays the same
		assertThat(share(Share.Target.tour(tour), "showEnd", "showPictures")).isEqualTo(path);
		mvc.perform(get(path + "/daten")).andExpect(jsonPath("$.coordinates[-1][1]").value(49.1))
			.andExpect(jsonPath("$.coordinates[0][1]").value(greaterThan(49.0044)));
	}

	/** Otherwise the place would be where the areas of several links overlap. */
	@Test
	void aPlaceHasTheSameAreaForAllLinks() throws Exception {
		Share.Target target = Share.Target.tour(tour);
		String first = coordinates(share(target, "showPictures"));
		send(target.path() + "/teilen/beenden");
		assertThat(coordinates(share(target, "showPictures"))).isEqualTo(first);

		// begins at another corner of the house
		List<Coordinate> other = new ArrayList<>(LINE);
		other.addFirst(new Coordinate(8.001, 49.0005, 100.0));
		long again = tours.insertImported(anna.id(), "Noch einmal", Bike.ROAD, List.of(), other, 11_200, 100, "again").orElseThrow();
		share(Share.Target.tour(again), "showPictures");
		assertThat(jdbc.sql("select count(*) from hidden_area").query(Integer.class).single()).isEqualTo(2);
		assertThat(jdbc.sql("select count(*) from hidden_area where lat = 49 and lon = 8").query(Integer.class).single()).isZero();
	}

	private String coordinates(String path) throws Exception {
		return mvc.perform(get(path + "/daten")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	@Test
	void anAreaIsOnlyCreatedOnceAlsoWithRequestsAtTheSameTime() {
		CompletableFuture.allOf(IntStream.range(0, 8).mapToObj(_ -> CompletableFuture.runAsync(() ->
			hidden.cut(anna.id(), LINE, new Share.Options(false, true, true)))).toArray(CompletableFuture[]::new)).join();
		assertThat(jdbc.sql("select count(*) from hidden_area").query(Integer.class).single()).isEqualTo(1);
	}

	/** The start is at least 500 m away from where the line begins, no matter how the area lies. */
	@Test
	void areasLieDifferentlyAroundTheirPlaces() {
		Set<Double> begins = new HashSet<>();
		for (int i = 0; i < 30; i++) {
			jdbc.sql("delete from hidden_area").update();
			Coordinate begin = hidden.cut(anna.id(), LINE, new Share.Options(false, true, true)).orElseThrow().coordinates().getFirst();
			assertThat(Geo.distance(LINE.getFirst(), begin)).isBetween(500.0, 1701.0);
			begins.add(begin.lat());
		}
		assertThat(begins).hasSizeGreaterThan(25);
	}

	@Test
	void thePlannerKnowsThatOthersSeeChanges() throws Exception {
		mvc.perform(get("/api/shares/tours/" + tour).with(user(anna))).andExpect(jsonPath("$.shared").value(false));
		share(Share.Target.tour(tour), "showStart", "showEnd", "showPictures");
		mvc.perform(get("/api/shares/tours/" + tour).with(user(anna))).andExpect(jsonPath("$.shared").value(true));
	}

	@Test
	void aRideTellsItsDayButNoTimes() throws Exception {
		String path = share(Share.Target.recording(ride), "showStart", "showEnd", "showPictures");

		String page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(page).contains("Frühe Runde", "Fr., 01.05.2026", "km/h").doesNotContain("Uhr", "06:17", "Pause", "Standzeit");
		String line = mvc.perform(get(path + "/daten")).andReturn().getResponse().getContentAsString();
		assertThat(line).doesNotContain("2026");
		String gpx = mvc.perform(get(path + "/gpx")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(gpx).contains("Frühe Runde").doesNotContain("<time", "<hr>");
	}

	@Test
	void picturesAreOnlyVisibleIfTheOwnerWantsThat() throws Exception {
		int picture = insertPicture(49.05);
		int atHome = insertPicture(49.0);
		String path = share(Share.Target.recording(ride), "showEnd");
		mvc.perform(get(path)).andExpect(content().string(not(containsString("/bilder/"))));
		mvc.perform(get(path + "/bilder/" + picture)).andExpect(status().isNotFound());

		share(Share.Target.recording(ride), "showEnd", "showPictures");
		String page = mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
		assertThat(page).contains(path + "/bilder/" + picture, "data-lat=\"49.05\"", "Bilder (1)").doesNotContain("/bilder/" + atHome);
		// nor for those who guess its number
		mvc.perform(get(path + "/bilder/" + atHome)).andExpect(status().isNotFound());
		mvc.perform(get(path + "/bilder/" + atHome + "/klein")).andExpect(status().isNotFound());
		mvc.perform(get(path + "/bilder/" + picture)).andExpect(status().isOk()).andExpect(content().bytes(new byte[]{1}))
			.andExpect(header().string("Cache-Control", containsString("no-store")));
		mvc.perform(get(path + "/bilder/" + picture + "/klein")).andExpect(content().bytes(new byte[]{2}));

		// those of something else are not shared with it
		String other = share(Share.Target.tour(tour), "showStart", "showEnd", "showPictures");
		mvc.perform(get(other + "/bilder/" + picture)).andExpect(status().isNotFound());
	}

	@Test
	void picturesEndWhenTheLineIsTooShort() throws Exception {
		int picture = insertPicture(49.05);
		String path = share(Share.Target.recording(ride), "showEnd", "showPictures");
		mvc.perform(get(path + "/bilder/" + picture)).andExpect(status().isOk());
		jdbc.sql("update recording set coordinates = '[[8, 49], [8, 49.004]]', times = null").update();
		for (String address : List.of(path, path + "/bilder/" + picture)) {
			mvc.perform(get(address)).andExpect(status().isNotFound());
		}
	}

	/** Only one section is open: the trails if there are any, otherwise the surfaces. */
	@Test
	void trailsMatterMostForMountainBikes() throws Exception {
		String path = share(Share.Target.recording(ride), "showStart", "showEnd", "showPictures");
		String trails = "<details[^>]*id=\"tour-trails\"[^>]*open=\"open\"";
		String surfaces = "<details[^>]*id=\"tour-surfaces\"[^>]*open=\"open\"";
		setSurfaces("""
			[{"surface": "SOIL", "trail": "S1", "fromMeters": 0, "toMeters": 11000}]""");
		assertThat(page(path)).containsPattern(surfaces).doesNotContain("tour-trails");

		jdbc.sql("update recording set bike = 'MTB'").update();
		assertThat(page(path)).containsPattern(trails).doesNotContainPattern(surfaces);

		setSurfaces("""
			[{"surface": "ASPHALT", "fromMeters": 0, "toMeters": 11000}]""");
		assertThat(page(path)).containsPattern(surfaces).doesNotContainPattern(trails);
	}

	private void setSurfaces(String json) {
		jdbc.sql("update recording set surfaces = :json::jsonb").param("json", json).update();
	}

	private String page(String path) throws Exception {
		return mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
	}

	/** Tours and rides are in one list, which does not exist as long as nothing is shared. */
	@Test
	void everythingSharedIsInOneList() throws Exception {
		mvc.perform(get("/touren/geteilt").with(user(anna))).andExpect(redirectedUrl("/touren"));
		String none = mvc.perform(get("/touren").with(user(anna))).andReturn().getResponse().getContentAsString();
		assertThat(none).contains("data-shares=\"false\"").containsOnlyOnce("href=\"/touren/geteilt\"");

		String tourLink = share(Share.Target.tour(tour), "showStart", "showEnd");
		String rideLink = share(Share.Target.recording(ride), "showStart", "showEnd", "showPictures");
		SignedInUser ben = new SignedInUser(users.insert("ben", "", Role.USER), "ben", Role.USER, false, null);
		mvc.perform(get("/touren/geteilt").with(user(ben))).andExpect(redirectedUrl("/touren"));
		mvc.perform(get("/api/shares/lines").with(user(ben))).andExpect(jsonPath("$.features", hasSize(0)));

		String list = mvc.perform(get("/touren/geteilt").with(user(anna))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(list).contains("data-shares=\"true\"", "data-path=\"/touren/" + tour + "\"", "data-path=\"/aufzeichnungen/" + ride + "\"",
			"seit heute").containsOnlyOnce(">mit Bildern<").containsSubsequence("Frühe Runde", rideLink + "\"", "Zur Burg", tourLink + "\"");
		mvc.perform(get("/api/shares/lines").with(user(anna))).andExpect(jsonPath("$.features", hasSize(2)))
			.andExpect(jsonPath("$.features[0].properties.paths[0]").value("/touren/" + tour))
			.andExpect(jsonPath("$.features[1].properties.paths[0]").value("/aufzeichnungen/" + ride));
	}

	@Test
	void anEndedLinkNeverWorksAgain() throws Exception {
		String path = share(Share.Target.tour(tour), "showStart", "showEnd", "showPictures");
		assertThat(send("/touren/" + tour + "/teilen/beenden")).contains("Link erstellen");

		for (String address : List.of(path, path + "/daten", path + "/gpx", "/geteilt/unbekannt")) {
			mvc.perform(get(address)).andExpect(status().isNotFound());
		}
		mvc.perform(get(path)).andExpect(content().string(containsString("Dieser Link gilt nicht mehr")));

		String next = share(Share.Target.tour(tour), "showStart", "showEnd", "showPictures");
		assertThat(next).isNotEqualTo(path);
		mvc.perform(get(next)).andExpect(status().isOk());
		mvc.perform(get(path)).andExpect(status().isNotFound());
	}

	/** Whoever has kept the address of a picture can not open it any longer, also not after it is shared again. */
	@Test
	void picturesEndWithTheirLink() throws Exception {
		int picture = insertPicture(49.05);
		Share.Target target = Share.Target.recording(ride);
		String path = share(target, "showStart", "showEnd", "showPictures");
		List<String> addresses = List.of(path + "/bilder/" + picture, path + "/bilder/" + picture + "/klein");
		for (String address : addresses) {
			mvc.perform(get(address)).andExpect(status().isOk());
		}

		send(target.path() + "/teilen/beenden");
		for (String address : addresses) {
			mvc.perform(get(address)).andExpect(status().isNotFound());
		}

		String next = share(target, "showStart", "showEnd", "showPictures");
		mvc.perform(get(next + "/bilder/" + picture)).andExpect(status().isOk());
		for (String address : addresses) {
			mvc.perform(get(address)).andExpect(status().isNotFound());
		}
	}

	@Test
	void thereIsOnlyOneLinkAlsoWithRequestsAtTheSameTime() {
		CompletableFuture.allOf(IntStream.range(0, 8).mapToObj(_ -> CompletableFuture.runAsync(() ->
			shares.save(anna.id(), Share.Target.tour(tour), Share.Options.DEFAULTS))).toArray(CompletableFuture[]::new)).join();
		assertThat(jdbc.sql("select count(*) from share").query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void linksEndWithTheTourAndWithTheAccount() throws Exception {
		String toTour = share(Share.Target.tour(tour), "showStart", "showEnd", "showPictures");
		String toRide = share(Share.Target.recording(ride), "showStart", "showEnd", "showPictures");
		jdbc.sql("update app_user set locked = true").update();
		mvc.perform(get(toRide)).andExpect(status().isNotFound());
		jdbc.sql("update app_user set locked = false").update();
		mvc.perform(get(toRide)).andExpect(status().isOk());

		tours.delete(anna.id(), tour);
		mvc.perform(get(toTour)).andExpect(status().isNotFound());
	}

	@Test
	void explainsThatALineIsTooShortToHideItsEnds() throws Exception {
		tour = tours.insertImported(anna.id(), "Kurz", Bike.ROAD, List.of(), LINE.subList(0, 11), 1100, 10, "short").orElseThrow();
		assertThat(send("/touren/" + tour + "/teilen")).contains("zu kurz");
		assertThat(shares.find(anna.id(), Share.Target.tour(tour))).isEmpty();
		mvc.perform(get(share(Share.Target.tour(tour), "showStart", "showEnd", "showPictures"))).andExpect(status().isOk());
	}

	@Test
	void theSharedAccountCanNotShare() throws Exception {
		SignedInUser demo = new SignedInUser(anna.id(), "demo", Role.DEMO, false, null);
		for (String path : List.of("/touren/" + tour + "/teilen", "/aufzeichnungen/" + ride + "/teilen")) {
			mvc.perform(post(path).with(user(demo)).with(csrf())).andExpect(status().isForbidden());
			mvc.perform(get(path).with(user(demo))).andExpect(status().isForbidden());
		}
		mvc.perform(get("/touren/" + tour).with(user(demo))).andExpect(status().isOk())
			.andExpect(content().string(not(containsString("data-share="))));
	}
}
