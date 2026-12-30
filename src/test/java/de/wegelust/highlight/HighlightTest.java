package de.wegelust.highlight;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.picture.Photos;
import de.wegelust.region.RegionsChanged;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class HighlightTest {

	private static final String OUTLINE = "square\n1\n 8 49\n 9 49\n 9 50\n 8 50\nEND\nEND\n";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private ApplicationEventPublisher events;
	@MockitoBean
	private RoutingProvider routing;

	private SignedInUser anna;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording, highlight, picture, region restart identity cascade").update();
		anna = new SignedInUser(users.insert("anna", "", Role.USER), "anna", Role.USER, false, null);
		jdbc.sql("insert into region (id, name, state, outline) values ('r', 'R', 'DONE', :outline)").param("outline", OUTLINE).update();
		place("node/1", "Dorfladen", 8.5, 49.5);
		when(routing.route(any(), any(), any())).thenAnswer(call ->
			new RoutingProvider.Leg(List.of(call.getArgument(0), call.getArgument(1)), 12));
	}

	@AfterEach
	void removeRegions() {
		jdbc.sql("delete from region").update();
		events.publishEvent(new RegionsChanged());
	}

	private void place(String id, String name, double lon, double lat) {
		jdbc.sql("""
				insert into place (region_id, id, category, type, name, lon, lat, radius, tile_x, tile_y)
				values ('r', :id, 'SUPPLY', 'SUPERMARKET', :name, :lon, :lat, 0, :x, :y)""")
			.param("id", id).param("name", name).param("lon", lon).param("lat", lat)
			// as in Tile
			.param("x", (int) Math.floor(lon / 0.15)).param("y", (int) Math.floor(lat / 0.1)).update();
	}

	/** As after the next import of the region. */
	private void change(String sql) {
		jdbc.sql(sql).update();
		events.publishEvent(new RegionsChanged());
	}

	private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
		return mvc.perform(request.with(user(anna)).with(csrf()));
	}

	private ResultActions create(String values) throws Exception {
		return perform(post("/api/highlights").contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Bester Kuchen\", " + values + "}"));
	}

	private void createShop() throws Exception {
		create("\"lon\": 1, \"lat\": 1, \"poiId\": \"node/1\"").andExpect(status().isOk()).andExpect(jsonPath("$.id").value("highlight/1"));
	}

	private void decide(String parameters) throws Exception {
		perform(post("/api/highlights/1/decision?" + parameters)).andExpect(status().isOk());
	}

	private ResultActions list() throws Exception {
		return perform(get("/api/highlights")).andExpect(status().isOk());
	}

	@Test
	void createsEditsAndDeletes() throws Exception {
		create("\"lon\": 8.1, \"lat\": 49.1, \"description\": \" \"").andExpect(status().isOk());
		perform(put("/api/highlights/1").contentType(MediaType.APPLICATION_JSON).content("{\"name\": \" Aussicht \", \"description\": \"Bank\"}"))
			.andExpect(status().isOk());
		list().andExpect(jsonPath("$[0].name").value("Aussicht")).andExpect(jsonPath("$[0].description").value("Bank"))
			.andExpect(jsonPath("$[0].poiId").value(nullValue())).andExpect(jsonPath("$[0].lon").value(8.1));
		decide("decision=MOVED&lon=8.2&lat=49.2");
		list().andExpect(jsonPath("$[0].lon").value(8.2));
		perform(delete("/api/highlights/1")).andExpect(status().isOk());
		list().andExpect(jsonPath("$", hasSize(0)));

		create("\"lon\": 200, \"lat\": 49.1").andExpect(status().isBadRequest());
	}

	@Test
	void aPlaceIsOnlyOneHighlight() throws Exception {
		createShop();
		list().andExpect(jsonPath("$[0].poiType").value("SUPERMARKET")).andExpect(jsonPath("$[0].lon").value(8.5));
		create("\"lon\": 1, \"lat\": 1, \"poiId\": \"node/1\"").andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value(containsString("schon ein Highlight")));
	}

	@Test
	void followsSmallChangesOfItsPlace() throws Exception {
		createShop();
		change("update place set lat = 49.5003");
		list().andExpect(jsonPath("$[0].lat").value(49.5003)).andExpect(jsonPath("$[0].problem").value(nullValue()));

		// the user knows better where the entrance is
		decide("decision=MOVED&lon=8.501&lat=49.5");
		change("update place set lat = 49.5001");
		list().andExpect(jsonPath("$[0].lon").value(8.501)).andExpect(jsonPath("$[0].lat").value(49.5));
	}

	@Test
	void asksAboutAPlaceThatHasMoved() throws Exception {
		createShop();
		change("update place set lat = 49.51");
		list().andExpect(jsonPath("$[0].problem").value("MOVED")).andExpect(jsonPath("$[0].lat").value(49.5))
			.andExpect(jsonPath("$[0].replacements[0].lat").value(49.51));

		decide("decision=KEEP");
		change("update place set name = name");
		list().andExpect(jsonPath("$[0].problem").value(nullValue())).andExpect(jsonPath("$[0].lat").value(49.5));

		change("update place set lat = 49.52");
		decide("decision=MOVED&poiId=node/1");
		list().andExpect(jsonPath("$[0].problem").value(nullValue())).andExpect(jsonPath("$[0].lat").value(49.52));
	}

	@Test
	void asksAboutANewName() throws Exception {
		createShop();
		change("update place set name = 'Marktladen'");
		list().andExpect(jsonPath("$[0].problem").value("RENAMED")).andExpect(jsonPath("$[0].newName").value("Marktladen"))
			.andExpect(jsonPath("$[0].name").value("Bester Kuchen"));
		decide("decision=RENAMED");
		change("update place set name = name");
		list().andExpect(jsonPath("$[0].problem").value(nullValue())).andExpect(jsonPath("$[0].name").value("Marktladen"));
	}

	@Test
	void asksAboutAMissingPlaceAndOffersOnesNearby() throws Exception {
		createShop();
		place("node/2", "Neu eingezeichnet", 8.5, 49.501);
		place("node/3", "Zu weit weg", 8.5, 49.52);
		change("delete from place where id = 'node/1'");
		list().andExpect(jsonPath("$[0].problem").value("MISSING")).andExpect(jsonPath("$[0].replacements", hasSize(1)))
			.andExpect(jsonPath("$[0].replacements[0].poiId").value("node/2"));

		decide("decision=MOVED&poiId=node/2");
		list().andExpect(jsonPath("$[0].problem").value(nullValue())).andExpect(jsonPath("$[0].poiId").value("node/2"))
			.andExpect(jsonPath("$[0].name").value("Bester Kuchen"));
		perform(post("/api/highlights/1/decision?decision=MOVED&poiId=node/9")).andExpect(status().isConflict());
	}

	@Test
	void doesNotAskAgainAboutAMissingPlaceThatStays() throws Exception {
		createShop();
		change("delete from place");
		decide("decision=KEEP");
		change("delete from place");
		list().andExpect(jsonPath("$[0].problem").value(nullValue())).andExpect(jsonPath("$[0].poiId").value(nullValue()))
			.andExpect(jsonPath("$[0].poiType").value("SUPERMARKET"));
	}

	@Test
	void theQuestionDisappearsWithItsReason() throws Exception {
		createShop();
		change("delete from place");
		place("node/1", "Dorfladen", 8.5, 49.5);
		change("update place set name = name");
		list().andExpect(jsonPath("$[0].problem").value(nullValue()));
	}

	@Test
	void knowsClosedPlaces() throws Exception {
		createShop();
		jdbc.sql("insert into closed_place values ('r', 'node/1')").update();
		change("delete from place");
		list().andExpect(jsonPath("$[0].problem").value("CLOSED"));

		decide("decision=GONE");
		change("delete from place");
		list().andExpect(jsonPath("$[0].archived").value(true)).andExpect(jsonPath("$[0].problem").value(nullValue()));
		decide("decision=RESTORE");
		list().andExpect(jsonPath("$[0].archived").value(false));
	}

	/** Nothing is known about the place then. */
	@Test
	void doesNotAskAfterARegionHasBeenRemoved() throws Exception {
		createShop();
		change("delete from region");
		list().andExpect(jsonPath("$[0].problem").value(nullValue()));
	}

	@Test
	void toursContainHighlights() throws Exception {
		createShop();
		create("\"lon\": 8.1, \"lat\": 49.1");
		String tour = """
			{"name": "Tour", "mode": "A_TO_B", "profile": "GRAVEL_UNPAVED", "pois": [], "waypointPois": [],
			 "highlights": ["highlight/2", "highlight/99"],
			 "waypoints": [{"lon": 8.0, "lat": 49.0}, {"lon": 8.5, "lat": 49.5, "label": "Bester Kuchen", "poiId": "highlight/1"}]}""";
		perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(tour)).andExpect(status().isOk());

		perform(get("/api/tours/1")).andExpect(jsonPath("$.highlights", hasSize(1))).andExpect(jsonPath("$.highlights[0].id").value("highlight/2"))
			.andExpect(jsonPath("$.waypointPois[0].id").value("highlight/1")).andExpect(jsonPath("$.waypointPois[0].type").value("HIGHLIGHT"));
		list().andExpect(jsonPath("$[0].tours").value(1));
		perform(get("/touren/1")).andExpect(content().string(containsString("Vorgemerkt (1)"))).andExpect(content().string(not(containsString("umgezogen"))));

		decide("decision=MOVED&lon=8.6&lat=49.6");
		perform(get("/api/tours/1")).andExpect(jsonPath("$.waypoints[1].lon").value(8.5)).andExpect(jsonPath("$.waypointPois[0].lon").value(8.6));
		perform(get("/touren/1")).andExpect(content().string(containsString("umgezogen")));

		perform(delete("/api/highlights/1"));
		perform(get("/api/tours/1")).andExpect(jsonPath("$.waypointPois", hasSize(0))).andExpect(jsonPath("$.waypoints[1].label").value("Bester Kuchen"));
		perform(put("/api/tours/1").contentType(MediaType.APPLICATION_JSON).content(tour.replace("\"highlight/2\", ", ""))).andExpect(status().isOk());
		perform(get("/api/tours/1")).andExpect(jsonPath("$.highlights", hasSize(0)));
		// the user has created it, so it stays
		list().andExpect(jsonPath("$", hasSize(1)));
	}

	/** Nobody may find out about the highlights of others by using their ids. */
	@Test
	void toursDoNotContainHighlightsOfOthers() throws Exception {
		createShop();
		SignedInUser ben = new SignedInUser(users.insert("ben", "", Role.USER), "ben", Role.USER, false, null);
		mvc.perform(post("/api/tours").with(user(ben)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
			{"name": "Tour", "mode": "A_TO_B", "profile": "GRAVEL_UNPAVED", "pois": [], "waypointPois": [], "highlights": ["highlight/1"],
			 "waypoints": [{"lon": 8.0, "lat": 49.0}, {"lon": 8.5, "lat": 49.5, "poiId": "highlight/1"}]}""")).andExpect(status().isOk());
		mvc.perform(get("/api/tours/1").with(user(ben))).andExpect(jsonPath("$.highlights", hasSize(0)))
			.andExpect(jsonPath("$.waypointPois", hasSize(0)));
		mvc.perform(get("/api/highlights").with(user(ben))).andExpect(jsonPath("$", hasSize(0)));
		assertThat(jdbc.sql("select count(*) from tour_highlight").query(Integer.class).single()).isZero();
	}

	@Test
	void picturesBelongToAHighlight() throws Exception {
		createShop();
		byte[] photo = Photos.plain(300, 200, "jpeg");
		for (int i = 0; i < 2; i++) {
			mvc.perform(multipart("/api/highlights/1/pictures").file(new MockMultipartFile("file", photo)).with(user(anna)).with(csrf()))
				.andExpect(status().isOk());
		}
		mvc.perform(multipart("/api/highlights/1/pictures").file(new MockMultipartFile("file", "Text".getBytes())).with(user(anna)).with(csrf()))
			.andExpect(status().isUnprocessableContent());
		list().andExpect(jsonPath("$[0].pictures", hasSize(1)));
		perform(get("/bilder/1/klein")).andExpect(status().isOk());
		perform(get("/konto/export")).andExpect(status().isOk());

		perform(delete("/api/highlights/1/pictures/9")).andExpect(status().isNotFound());
		perform(delete("/api/highlights/1/pictures/1")).andExpect(status().isOk());
		list().andExpect(jsonPath("$[0].pictures", hasSize(0)));
	}

	private SignedInUser add(String name, Role role) {
		return new SignedInUser(users.insert(name, "", role), name, role, false, null);
	}

	private ResultActions performAs(SignedInUser user, MockHttpServletRequestBuilder request) throws Exception {
		return mvc.perform(request.with(user(user)).with(csrf()));
	}

	private ResultActions shared(SignedInUser user) throws Exception {
		return performAs(user, get("/api/highlights/shared")).andExpect(status().isOk());
	}

	private void share(boolean shared) throws Exception {
		perform(put("/api/highlights/1").contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\": \"Bester Kuchen\", \"description\": \"Käse\", \"shared\": " + shared + "}")).andExpect(status().isOk());
	}

	private void addPicture() throws Exception {
		mvc.perform(multipart("/api/highlights/1/pictures").file(new MockMultipartFile("file", Photos.plain(300, 200, "jpeg")))
			.with(user(anna)).with(csrf())).andExpect(status().isOk());
	}

	/** One tour leads to the first highlight, the other one has it next to the route. */
	private void createTours(SignedInUser user) throws Exception {
		for (String values : List.of("\"highlights\": [], \"waypoints\": [{\"lon\": 8.0, \"lat\": 49.0}, "
				+ "{\"lon\": 8.5, \"lat\": 49.5, \"label\": \"Bester Kuchen\", \"poiId\": \"highlight/1\"}]",
			"\"highlights\": [\"highlight/1\"], \"waypoints\": [{\"lon\": 8.0, \"lat\": 49.0}, {\"lon\": 8.1, \"lat\": 49.1}]")) {
			performAs(user, post("/api/tours").contentType(MediaType.APPLICATION_JSON).content("""
				{"name": "Tour", "mode": "A_TO_B", "profile": "GRAVEL_UNPAVED", "pois": [], "waypointPois": [], %s}""".formatted(values)))
				.andExpect(status().isOk());
		}
	}

	@Test
	void sharesOnlyWhatTheCreatorWantsTo() throws Exception {
		SignedInUser ben = add("ben", Role.USER);
		createShop();
		addPicture();
		shared(ben).andExpect(jsonPath("$.highlights", hasSize(0)));
		performAs(ben, get("/bilder/1")).andExpect(status().isNotFound());

		share(true);
		shared(ben).andExpect(jsonPath("$.highlights[0].name").value("Bester Kuchen")).andExpect(jsonPath("$.highlights[0].creator").value("anna"))
			.andExpect(jsonPath("$.highlights[0].fromOthers").value(true)).andExpect(jsonPath("$.highlights[0].key").value(1))
			.andExpect(jsonPath("$.toCheck", hasSize(0)));
		performAs(ben, get("/bilder/1")).andExpect(status().isOk());
		performAs(ben, get("/api/highlights")).andExpect(jsonPath("$", hasSize(0)));
		shared(anna).andExpect(jsonPath("$.highlights", hasSize(0)));

		// only the creator changes it
		performAs(ben, put("/api/highlights/1").contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Neu\"}")).andExpect(status().isNotFound());
		performAs(ben, delete("/api/highlights/1")).andExpect(status().isNotFound());
		performAs(ben, post("/api/highlights/1/decision?decision=GONE")).andExpect(status().isNotFound());
		performAs(ben, delete("/api/highlights/1/pictures/1")).andExpect(status().isNotFound());
		performAs(ben, post("/bilder/delete?picture=1")).andExpect(status().isNotFound());

		share(false);
		shared(ben).andExpect(jsonPath("$.highlights", hasSize(0)));
		performAs(ben, get("/bilder/1")).andExpect(status().isNotFound());
	}

	@Test
	void theDemoAccountDoesNotTakePart() throws Exception {
		SignedInUser demo = add("demo", Role.DEMO);
		createShop();
		addPicture();
		share(true);
		shared(demo).andExpect(jsonPath("$.highlights", hasSize(0)));
		performAs(demo, get("/bilder/1")).andExpect(status().isNotFound());
		performAs(demo, post("/api/highlights/1/report?text=Zu")).andExpect(status().isNotFound());
		createTours(demo);
		performAs(demo, get("/api/tours/2")).andExpect(jsonPath("$.highlights", hasSize(0)));
		performAs(demo, post("/api/highlights").contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\": \"A\", \"lon\": 8, \"lat\": 49, \"shared\": true}")).andExpect(status().isConflict());
	}

	@Test
	void theToursOfOthersKeepWhatIsNoLongerShared() throws Exception {
		SignedInUser ben = add("ben", Role.USER);
		createShop();
		share(true);
		createTours(ben);
		performAs(ben, get("/api/tours/1")).andExpect(jsonPath("$.waypointPois[0].creator").value("anna"));
		performAs(ben, get("/api/tours/2")).andExpect(jsonPath("$.highlights[0].description").value("Käse"));
		list().andExpect(jsonPath("$[0].tours").value(0));

		share(false);
		performAs(ben, get("/api/tours/1")).andExpect(jsonPath("$.waypointPois", hasSize(0))).andExpect(jsonPath("$.highlights", hasSize(0)))
			.andExpect(jsonPath("$.waypoints[1].label").value("Bester Kuchen"));
		performAs(ben, get("/api/tours/2")).andExpect(jsonPath("$.highlights", hasSize(1))).andExpect(jsonPath("$.highlights[0].name").value("Bester Kuchen"))
			.andExpect(jsonPath("$.highlights[0].description").value(nullValue())).andExpect(jsonPath("$.highlights[0].fromOthers").value(false));
	}

	@Test
	void staysWithoutItsCreator() throws Exception {
		SignedInUser ben = add("ben", Role.USER);
		SignedInUser chef = add("chef", Role.ADMIN);
		createShop();
		addPicture();
		create("\"lon\": 8.1, \"lat\": 49.1").andExpect(status().isOk());
		share(true);
		createTours(ben);
		users.delete(anna.id());

		assertThat(jdbc.sql("select count(*) from highlight").query(Integer.class).single()).isEqualTo(1);
		shared(ben).andExpect(jsonPath("$.highlights", hasSize(1))).andExpect(jsonPath("$.highlights[0].fromOthers").value(true))
			.andExpect(jsonPath("$.highlights[0].creator").value(nullValue()));
		performAs(ben, get("/bilder/1")).andExpect(status().isOk());
		performAs(ben, get("/api/tours/2")).andExpect(jsonPath("$.highlights", hasSize(1)));

		// nobody else could answer
		change("delete from place");
		shared(ben).andExpect(jsonPath("$.toCheck", hasSize(0)));
		shared(chef).andExpect(jsonPath("$.toCheck[0].problem").value("MISSING"));
		performAs(chef, delete("/api/highlights/1")).andExpect(status().isOk());
		performAs(ben, get("/bilder/1")).andExpect(status().isNotFound());
		performAs(ben, get("/api/tours/2")).andExpect(jsonPath("$.highlights", hasSize(1)));
	}

	@Test
	void othersReportWhatIsWrong() throws Exception {
		SignedInUser ben = add("ben", Role.USER);
		SignedInUser chef = add("chef", Role.ADMIN);
		createShop();
		performAs(ben, post("/api/highlights/1/report?text=Zu")).andExpect(status().isNotFound());
		performAs(chef, delete("/api/highlights/1")).andExpect(status().isNotFound());
		share(true);
		performAs(ben, post("/api/highlights/1/report?text= ")).andExpect(status().isBadRequest());
		performAs(ben, post("/api/highlights/1/report?text=Zu")).andExpect(status().isOk());

		shared(ben).andExpect(jsonPath("$.highlights[0].reported").value(true));
		list().andExpect(jsonPath("$[0].reports[0]").value("Zu"));
		shared(chef).andExpect(jsonPath("$.toCheck[0].reports[0]").value("Zu")).andExpect(jsonPath("$.toCheck[0].answered").value(false))
			.andExpect(jsonPath("$.toCheck[0].creator").value("anna"));

		// the creator alone cannot make it disappear
		decide("decision=KEEP");
		list().andExpect(jsonPath("$[0].reports", hasSize(0)));
		shared(chef).andExpect(jsonPath("$.toCheck[0].answered").value(true));
		performAs(chef, post("/api/highlights/1/decision?decision=KEEP")).andExpect(status().isOk());
		shared(chef).andExpect(jsonPath("$.toCheck", hasSize(0)));
	}
}
