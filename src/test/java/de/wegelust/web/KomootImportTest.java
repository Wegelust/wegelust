package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.fit.FitFiles;
import de.wegelust.geo.Coordinate;
import de.wegelust.picture.Photos;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.tour.TourRepository;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Files have the same structure as those of komootgpx 1.6. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class KomootImportTest {

	private static final Instant START = Instant.parse("2026-05-01T10:00:00Z");
	private static final String HIGHLIGHT = """
		<wpt lat="49.0101" lon="8.0"><ele>200</ele><name>Alte Hütte</name><cmt>https://bilder.example/1</cmt>
		<desc>Wandersfrau: Toller Kuchen</desc><src>Komoot</src>
		<link href="https://www.komoot.de/highlight/4711"><text>View POI on Komoot</text></link><type>Highlight</type></wpt>""";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private TourRepository tours;

	private SignedInUser anna;
	private SignedInUser ben;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording restart identity cascade").update();
		anna = new SignedInUser(users.insert("anna", "", Role.USER), "anna", Role.USER, false, null);
		ben = new SignedInUser(users.insert("ben", "", Role.USER), "ben", Role.USER, false, null);
	}

	/** One point each minute, about 220 m apart. Komoot writes times for planned tours as well. */
	private static byte[] komoot(int id, String name, double lon, String places) {
		String points = IntStream.rangeClosed(0, 60).mapToObj(i -> "<trkpt lat=\"%s\" lon=\"%s\"><ele>100</ele><time>%s</time></trkpt>"
			.formatted(49 + i * 0.002, lon, START.plusSeconds(60L * i))).collect(Collectors.joining());
		String link = "<link href=\"https://www.komoot.de/tour/" + id + "\"><text>View tour on Komoot</text></link>";
		return ("""
			<gpx xmlns="http://www.topografix.com/GPX/1/1"><metadata><name>%1$s</name><desc>Distance: 13.3km</desc>
			<author><name>Anna</name><link href="https://www.komoot.de/user/1"/></author>%2$s</metadata>%3$s
			<trk><name>%1$s</name>%2$s<trkseg>%4$s</trkseg></trk></gpx>""").formatted(name, link, places, points).getBytes(StandardCharsets.UTF_8);
	}

	private ResultActions send(byte[] gpx, String type, boolean force) throws Exception {
		return mvc.perform(multipart("/api/import/komoot").file(new MockMultipartFile("file", "1.gpx", null, gpx))
			.param("type", type).param("bike", "GRAVEL").param("force", String.valueOf(force)).with(user(anna)).with(csrf()))
			.andExpect(status().isOk());
	}

	private ResultActions sendPicture(int id, byte[] picture) throws Exception {
		return mvc.perform(multipart("/api/import/komoot/" + id + "/pictures").file(new MockMultipartFile("file", "1.jpg", null, picture))
			.with(user(anna)).with(csrf()));
	}

	private ResultActions show(String path) throws Exception {
		return mvc.perform(get(path).with(user(anna)));
	}

	private int count(String table) {
		return jdbc.sql("select count(*) from " + table).query(Integer.class).single();
	}

	@Test
	void theUsualImportRecognizesPlannedAndRiddenTours() throws Exception {
		for (String[] expected : new String[][]{{"Albtal", "PLANNED"}, {"Albtal (Completed)", "RIDDEN"}}) {
			mvc.perform(multipart("/api/import/preview").file(new MockMultipartFile("file", "1.gpx", null, komoot(1, expected[0], 8, HIGHLIGHT)))
					.with(user(anna)).with(csrf()))
				.andExpect(jsonPath("$.type").value(expected[1]))
				.andExpect(jsonPath("$.name").value("Albtal"))
				.andExpect(jsonPath("$.pois", hasSize(0)))
				.andExpect(jsonPath("$.highlights[0].name").value("Alte Hütte"));
		}
	}

	@Test
	void importsAPlannedTourWithItsHighlight() throws Exception {
		send(komoot(1, "Albtal", 8, HIGHLIGHT), "PLANNED", false).andExpect(jsonPath("$.outcome").value("NEW"))
			.andExpect(jsonPath("$.path").value("/touren/1"));
		// another tour with the same highlight
		send(komoot(2, "Murgtal", 8.0001, HIGHLIGHT), "PLANNED", false).andExpect(jsonPath("$.outcome").value("NEW"));

		assertThat(count("highlight")).isEqualTo(1);
		show("/api/tours/1").andExpect(jsonPath("$.name").value("Albtal"))
			.andExpect(jsonPath("$.highlights[0].type").value("HIGHLIGHT"))
			.andExpect(jsonPath("$.highlights[0].name").value("Alte Hütte"));
		show("/touren/1").andExpect(content().string(containsString("Highlights (1)")));
		show("/touren/1/gpx").andExpect(content().string(containsString("<type>Highlight</type>")))
			.andExpect(content().string(not(containsString("komoot")))).andExpect(content().string(not(containsString("Kuchen"))));

		tours.delete(anna.id(), 1);
		assertThat(count("highlight")).isEqualTo(1);
		tours.delete(anna.id(), 2);
		assertThat(count("highlight")).isZero();
	}

	@ParameterizedTest
	@CsvSource({"TOURING, Tour", "MTB, MTB"})
	void toursCanHaveABikeThatPlanningDoesNotKnow(String bike, String name) throws Exception {
		for (String[] tour : new String[][]{{"Albtal", "PLANNED"}, {"Murgtal (Completed)", "RIDDEN"}}) {
			mvc.perform(multipart("/api/import/komoot").file(new MockMultipartFile("file", "1.gpx", null, komoot(tour[0].length(), tour[0], 8, "")))
				.param("type", tour[1]).param("bike", bike).with(user(anna)).with(csrf())).andExpect(status().isOk());
		}

		for (String path : List.of("/touren/1", "/aufzeichnungen/1")) {
			show(path).andExpect(status().isOk()).andExpect(content().string(containsString("· " + name)))
				.andExpect(content().string(containsString("value=\"" + bike + "\" checked")));
			mvc.perform(post(path + "/details").param("name", "Neu").param("bike", "ROAD").with(user(anna)).with(csrf())).andExpect(redirectedUrl(path));
			show(path).andExpect(content().string(containsString("· Rennrad")))
				.andExpect(content().string(containsString("value=\"ROAD\" checked")))
				.andExpect(content().string(not(containsString("value=\"" + bike + "\""))));
		}
		show("/touren/1/fit").andExpect(status().isOk());
	}

	@Test
	void ridesKeepTheirHighlights() throws Exception {
		send(komoot(1, "Albtal (Completed)", 8, HIGHLIGHT), "RIDDEN", false).andExpect(jsonPath("$.path").value("/aufzeichnungen/1"));
		assertThat(recordings.findAll(anna.id()).getFirst().name()).isEqualTo("Albtal");

		jdbc.sql("delete from highlight").update();
		show("/api/recordings/1").andExpect(jsonPath("$.highlights[0].name").value("Alte Hütte"));
	}

	@Test
	void anotherImportOnlyChangesWhatTheUserWants() throws Exception {
		byte[] file = komoot(1, "Albtal", 8, "");
		send(file, "PLANNED", false);
		tours.rename(anna.id(), 1, "Mein Albtal");
		send(file, "PLANNED", false).andExpect(jsonPath("$.outcome").value("KNOWN"));

		byte[] changed = komoot(1, "Albtal", 8.1, HIGHLIGHT);
		send(changed, "PLANNED", false).andExpect(jsonPath("$.outcome").value("CHANGED"));
		assertThat(tours.findById(anna.id(), 1).orElseThrow().coordinates().getFirst().lon()).isEqualTo(8);
		send(changed, "PLANNED", true).andExpect(jsonPath("$.outcome").value("REPLACED"));
		assertThat(tours.findById(anna.id(), 1).orElseThrow()).satisfies(tour -> {
			assertThat(tour.coordinates().getFirst().lon()).isEqualTo(8.1);
			assertThat(tour.name()).isEqualTo("Mein Albtal");
		});
		send(changed, "PLANNED", false).andExpect(jsonPath("$.outcome").value("KNOWN"));

		tours.delete(anna.id(), 1);
		send(changed, "PLANNED", false).andExpect(jsonPath("$.outcome").value("DELETED")).andExpect(jsonPath("$.path").doesNotExist());
		show("/api/import/komoot").andExpect(jsonPath("$[0].id").value("1")).andExpect(jsonPath("$[0].deleted").value(true));
		sendPicture(1, Photos.plain(30, 20, "jpeg")).andExpect(status().isNotFound());
		send(changed, "PLANNED", true).andExpect(jsonPath("$.outcome").value("NEW"));
	}

	/** The recording of the device stays, and gets the highlights and pictures. */
	@Test
	void completesARideThatIsAlreadyThere() throws Exception {
		List<Coordinate> line = IntStream.rangeClosed(0, 60).mapToObj(i -> new Coordinate(8, 49 + i * 0.002, 100.0)).toList();
		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "a.fit", null, FitFiles.ride(START, 60, line)))
			.param("types", "RIDDEN").param("bikes", "ROAD").with(user(anna)).with(csrf())).andExpect(redirectedUrl("/aufzeichnungen/1"));

		byte[] file = komoot(1, "Albtal (Completed)", 8.0001, HIGHLIGHT);
		send(file, "RIDDEN", false).andExpect(jsonPath("$.outcome").value("DUPLICATE")).andExpect(jsonPath("$.path").value("/aufzeichnungen/1"));
		send(file, "RIDDEN", false).andExpect(jsonPath("$.outcome").value("KNOWN"));
		send(komoot(1, "Albtal (Completed)", 8.0002, ""), "RIDDEN", true).andExpect(jsonPath("$.outcome").value("DUPLICATE"));
		sendPicture(1, Photos.plain(30, 20, "jpeg")).andExpect(jsonPath("$.outcome").value("NEW"));

		assertThat(recordings.findAll(anna.id())).hasSize(1);
		assertThat(recordings.findFit(anna.id(), 1)).isPresent();
		show("/aufzeichnungen/1").andExpect(content().string(containsString("Highlights (1)")))
			.andExpect(content().string(containsString("Bilder (1)")));
	}

	@Test
	void picturesGetTheTimeOfTheRide() throws Exception {
		send(komoot(1, "Albtal (Completed)", 8, ""), "RIDDEN", false);
		byte[] photo = Photos.jpeg(400, 300, 1, "2026:05:03 20:00:00", 49.02, 8);
		sendPicture(1, photo).andExpect(jsonPath("$.outcome").value("NEW"));
		sendPicture(1, photo);

		assertThat(count("picture")).isEqualTo(1);
		assertThat(jdbc.sql("select taken_at from picture").query(java.time.OffsetDateTime.class).single().toInstant())
			.isEqualTo(START.plusSeconds(600));
		send(komoot(1, "Albtal (Completed)", 8, ""), "RIDDEN", false).andExpect(jsonPath("$.pictures", hasSize(1)));
		sendPicture(1, "kein Bild".getBytes()).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("UNREADABLE"));
	}

	@Test
	void deletedPicturesDoNotComeBack() throws Exception {
		send(komoot(1, "Albtal", 8, ""), "PLANNED", false);
		byte[] photo = Photos.plain(30, 20, "jpeg");
		sendPicture(1, photo);
		mvc.perform(post("/bilder/delete?picture=1").with(user(anna)).with(csrf())).andExpect(redirectedUrl("/touren/1"));
		sendPicture(1, photo);

		show("/bilder/1").andExpect(status().isNotFound());
		show("/touren/1").andExpect(content().string(not(containsString("data-picture=\"/bilder"))));
		assertThat(jdbc.sql("select content is null and thumbnail is null from picture").query(Boolean.class).single()).isTrue();
	}

	@Test
	void deletesSeveralPictures() throws Exception {
		send(komoot(1, "Albtal", 8, ""), "PLANNED", false);
		for (int width : List.of(30, 40, 50)) {
			sendPicture(1, Photos.plain(width, 20, "jpeg"));
		}
		show("/touren/1").andExpect(content().string(containsString("Bilder (3)")));

		// one is already gone
		mvc.perform(post("/bilder/delete?picture=9&picture=1&picture=3").with(user(anna)).with(csrf())).andExpect(redirectedUrl("/touren/1"))
			.andExpect(flash().attribute("picturesChanged", true));
		show("/touren/1").andExpect(content().string(containsString("Bilder (1)")))
			.andExpect(content().string(containsString("data-picture=\"/bilder/2\"")));
		mvc.perform(post("/bilder/delete?picture=1").with(user(anna)).with(csrf())).andExpect(status().isNotFound());
	}

	@Test
	void picturesBelongToTheirOwner() throws Exception {
		send(komoot(1, "Albtal", 8, ""), "PLANNED", false);
		mvc.perform(multipart("/touren/1/bilder").file(new MockMultipartFile("files", "a.jpg", null, Photos.jpeg(400, 300, 1,
				"2026:05:03 20:00:00", 49.02, 8))).file(new MockMultipartFile("files", "b.txt", null, "Text".getBytes()))
			.with(user(anna)).with(csrf())).andExpect(redirectedUrl("/touren/1"));

		show("/bilder/1").andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
			.andExpect(header().string("Cache-Control", containsString("private")));
		show("/bilder/1/klein").andExpect(status().isOk());
		for (String path : List.of("/bilder/1", "/bilder/1/klein")) {
			mvc.perform(get(path).with(user(ben))).andExpect(status().isNotFound());
			mvc.perform(get(path)).andExpect(status().is3xxRedirection());
		}
		mvc.perform(post("/bilder/delete?picture=1").with(user(ben)).with(csrf())).andExpect(status().isNotFound());
		mvc.perform(multipart("/touren/1/bilder").file(new MockMultipartFile("files", "a.jpg", null, Photos.plain(30, 20, "jpeg")))
			.with(user(ben)).with(csrf())).andExpect(status().isNotFound());
		mvc.perform(multipart("/api/import/komoot/1/pictures").file(new MockMultipartFile("file", "a.jpg", null, Photos.plain(30, 20, "jpeg")))
			.with(user(ben)).with(csrf())).andExpect(status().isNotFound());
	}

	@Test
	void rejectsOtherFiles() throws Exception {
		send("<gpx/>".getBytes(), "PLANNED", false).andExpect(jsonPath("$.outcome").value("UNREADABLE"));
		send("<gpx><trk><trkseg><trkpt lat='49' lon='8'/><trkpt lat='49.1' lon='8'/></trkseg></trk></gpx>".getBytes(), "PLANNED", false)
			.andExpect(jsonPath("$.outcome").value("UNREADABLE"));
	}
}
