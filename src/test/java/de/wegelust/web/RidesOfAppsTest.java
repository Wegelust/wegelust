package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.fit.FitFiles;
import de.wegelust.geo.Coordinate;
import de.wegelust.gpx.Gpx;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UploadTokens;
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
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Apps send rides with a token, without a session. */
@SpringBootTest(properties = "wegelust.users.storage-limit=100KB")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RidesOfAppsTest {

	private static final Instant START = Instant.parse("2026-05-01T06:30:00Z");
	private static final List<Coordinate> LINE = IntStream.rangeClosed(0, 60)
		.mapToObj(i -> new Coordinate(8, 49 + i * 0.002, 100.0)).toList();
	private static final byte[] GPX = Gpx.write("", LINE, IntStream.rangeClosed(0, 60).mapToObj(i -> START.plusSeconds(i * 60L)).toList(), List.of());

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private UploadTokens tokens;
	@Autowired
	private RecordingRepository recordings;

	private SignedInUser anna;
	private String token;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording cascade").update();
		anna = new SignedInUser(users.insert("anna", "", Role.USER), "anna", Role.USER, false, null);
		token = tokens.create(anna.id());
	}

	private ResultActions send(String id, byte[] body) throws Exception {
		return mvc.perform(post("/api/rides?source=APPLE_HEALTH").queryParam("id", id).header("Authorization", "Bearer " + token)
			.contentType("application/gpx+xml").content(body));
	}

	private ResultActions known(String token) throws Exception {
		return mvc.perform(get("/api/rides?source=APPLE_HEALTH").header("Authorization", "Bearer " + token));
	}

	@Test
	void storesEachRideOnce() throws Exception {
		send("a", GPX).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("NEW"));
		assertThat(recordings.findAll(anna.id())).singleElement().satisfies(ride -> {
			assertThat(ride.name()).isEqualTo("Fahrt vom 01.05.2026");
			assertThat(ride.startedAt().toInstant()).isEqualTo(START);
		});
		send("a", GPX).andExpect(jsonPath("$.outcome").value("KNOWN"));
		send("b", GPX).andExpect(jsonPath("$.outcome").value("DUPLICATE"));
		// another device does not record exactly the same points
		List<Coordinate> line = LINE.stream().map(point -> new Coordinate(point.lon() + 0.0002, point.lat(), 100.0)).toList();
		send("c", FitFiles.ride(START, 60, line)).andExpect(jsonPath("$.outcome").value("REPLACED"));

		// deleted rides do not come back
		recordings.delete(anna.id(), recordings.findAll(anna.id()).getFirst().id());
		known(token).andExpect(status().isOk()).andExpect(jsonPath("$.ids", contains("a", "b", "c")));
		send("a", GPX).andExpect(jsonPath("$.outcome").value("KNOWN"));
		assertThat(recordings.findAll(anna.id())).isEmpty();
	}

	@Test
	void explainsWhatIsWrong() throws Exception {
		send("a", new byte[0]).andExpect(status().isUnprocessableContent());
		send("a", "kaputt".getBytes()).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").isNotEmpty());
		send("a", new byte[25 * 1024 * 1024 + 1]).andExpect(status().isContentTooLarge()).andExpect(jsonPath("$.detail").isNotEmpty());
		send(" ", GPX).andExpect(status().isBadRequest());
		send("x".repeat(101), GPX).andExpect(status().isBadRequest());
		byte[] large = (new String(GPX) + " ".repeat(100_000)).getBytes();
		send("a", large).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail", containsString("Speicherplatz")));
		// none of them counts as known
		send("a", GPX).andExpect(jsonPath("$.outcome").value("NEW"));
	}

	@Test
	void theTokenIsOnlyForSendingRides() throws Exception {
		mvc.perform(get("/api/rides?source=APPLE_HEALTH")).andExpect(status().isUnauthorized());
		known("falsch").andExpect(status().isUnauthorized());
		// the token opens nothing else, and a session does not open this
		mvc.perform(get("/api/import/garmin").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
		mvc.perform(get("/touren").header("Authorization", "Bearer " + token)).andExpect(status().is3xxRedirection());
		mvc.perform(get("/api/rides?source=APPLE_HEALTH").with(user(anna))).andExpect(status().isUnauthorized());

		MockHttpServletResponse response = known(token).andExpect(status().isOk()).andReturn().getResponse();
		assertThat(response.getHeaders("Set-Cookie")).isEmpty();
		assertThat(tokens.find(anna.id()).orElseThrow().lastUsedAt()).isNotNull();

		jdbc.sql("update app_user set locked = true").update();
		known(token).andExpect(status().isUnauthorized());
		jdbc.sql("update app_user set locked = false").update();
		String next = tokens.create(anna.id());
		known(token).andExpect(status().isUnauthorized());
		known(next).andExpect(status().isOk());
		tokens.revoke(anna.id());
		known(next).andExpect(status().isUnauthorized());
	}

	@Test
	void eachTokenBelongsToOneUser() throws Exception {
		send("a", GPX);
		long ben = users.insert("ben", "", Role.USER);
		known(tokens.create(ben)).andExpect(jsonPath("$.ids").isEmpty());
	}

	@Test
	void showsTheTokenOnlyOnce() throws Exception {
		String page = mvc.perform(post("/einstellungen/dienste/apple").with(user(anna)).with(csrf())).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		Matcher field = Pattern.compile("id=\"upload-token\" value=\"([\\w-]{43})\"").matcher(page);
		assertThat(field.find()).isTrue();
		known(field.group(1)).andExpect(status().isOk());

		mvc.perform(get("/einstellungen/dienste").with(user(anna))).andExpect(content().string(containsString("zuletzt benutzt")))
			.andExpect(content().string(not(containsString(field.group(1)))));
		mvc.perform(post("/einstellungen/dienste/apple/entfernen").with(user(anna)).with(csrf()));
		known(field.group(1)).andExpect(status().isUnauthorized());

		SignedInUser demo = new SignedInUser(99, "demo", Role.DEMO, false, null);
		mvc.perform(post("/einstellungen/dienste/apple").with(user(demo)).with(csrf())).andExpect(status().isForbidden());
	}
}
