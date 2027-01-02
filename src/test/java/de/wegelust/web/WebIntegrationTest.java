package de.wegelust.web;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiCoverage;
import de.wegelust.poi.PoiException;
import de.wegelust.poi.PoiProvider;
import de.wegelust.poi.PoiType;
import de.wegelust.recording.RecordingsChanged;
import de.wegelust.region.RegionsChanged;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.settings.MapSettings;
import de.wegelust.settings.Remembered;
import de.wegelust.settings.RememberedRepository;
import de.wegelust.suggestion.Criteria;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"wegelust.suggestions.max-candidates=20", "wegelust.version.commit=abc1234",
	"wegelust.version.time=2026-07-29T10:48:59+02:00"})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, WebIntegrationTest.SignedIn.class})
class WebIntegrationTest {

	private static final SignedInUser USER = new SignedInUser(1, "anna", Role.USER, false, null);

	private static final String TOUR = """
		{"name": "%s", "mode": "%s", "profile": "GRAVEL_UNPAVED",
		 "waypoints": [{"lon": 8.0, "lat": 49.0}, {"lon": 8.0, "lat": 49.1, "poiId": "node/2"}],
		 "waypointPois": [{"id": "node/2", "type": "BAKERY", "name": "Bäcker", "lon": 8.0, "lat": 49.1}],
		 "pois": [{"id": "node/1", "type": "CEMETERY", "name": null, "openingHours": null,
		  "website": "https://friedhof.example", "bikeFriendly": true, "tents": true, "lon": 8.01, "lat": 49.05}]}""";

	private static final String SUGGESTION_REQUEST = """
		{"start": {"lon": 8.4, "lat": 49.0}, "profile": "ROAD_QUIET", "distanceMeters": %d,
		 "distanceToleranceMeters": 5000, "ascentMeters": null, "ascentToleranceMeters": 100, "ways": "NEW",
		 "stops": [{"types": ["BAKERY"], "meters": 20000}]}""";

	/** About 22 km to the north. */
	private static final String ALTERNATIVES_REQUEST = """
		{"waypoints": [{"lon": 8.4, "lat": 49.0, "label": "Zuhause"}, {"lon": 8.4, "lat": 49.2, "label": "Ziel"}], "mode": "A_TO_B",
		 "profile": "ROAD_QUIET", "fromMeters": %d, "toMeters": %d, "ways": "NEW"}""";

	/** About 220 km to the north, with a day of rest. */
	private static final String TRIP_REQUEST = """
		{"start": {"lon": 8.4, "lat": 49.0}, "destination": {"lon": 8.4, "lat": 51.0}, "profile": "ROAD_QUIET",
		 "days": %d, "restDays": 1, "limits": {"distanceMeters": %d, "ascentMeters": 1000},
		 "lodging": {"types": ["HOTEL"], "maxDistanceMeters": 2000}, "supply": null}""";

	private static final String GPX = """
		<gpx><trk><name>Runde</name><trkseg>
		<trkpt lat="49.0" lon="8.0"><ele>100</ele><time>%s</time></trkpt>
		<trkpt lat="49.008" lon="8.0"><ele>150</ele></trkpt>
		</trkseg></trk></gpx>""";

	/** Climbs about 60 m on 1 km, with a pause of 10 minutes in the middle. */
	private static final String RIDE = """
		<gpx><trk><name>Bergfahrt</name><trkseg>
		<trkpt lat="49.0" lon="8.0"><ele>100</ele><time>2026-05-01T10:00:00Z</time></trkpt>
		<trkpt lat="49.0045" lon="8.0"><ele>130</ele><time>2026-05-01T10:03:00Z</time></trkpt>
		<trkpt lat="49.0045" lon="8.0"><ele>130</ele><time>2026-05-01T10:13:00Z</time></trkpt>
		<trkpt lat="49.009" lon="8.0"><ele>160</ele><time>2026-05-01T10:16:00Z</time></trkpt>
		</trkseg></trk></gpx>""";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private ApplicationEventPublisher events;
	@Autowired
	private SettingsRepository settings;
	@Autowired
	private RememberedRepository remembered;
	@MockitoBean
	private RoutingProvider routing;
	@Autowired
	private RouteService routes;
	@MockitoBean
	private PoiProvider poiProvider;
	@MockitoBean
	private PoiCoverage poiCoverage;

	/** All requests come from the same user, with a valid token. */
	@TestConfiguration(proxyBeanMethods = false)
	static class SignedIn {

		@Bean
		MockMvcBuilderCustomizer signedIn() {
			return builder -> builder.defaultRequest(get("/").with(user(USER)).with(csrf()));
		}
	}

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording restart identity cascade").update();
		assertThat(users.insert(USER.getUsername(), "-", USER.role())).isEqualTo(USER.id());
		settings.update(USER.id(), Settings.DEFAULTS);
		settings.updateMap(USER.id(), MapSettings.DEFAULTS);
		events.publishEvent(new RecordingsChanged(USER.id()));
		when(poiCoverage.covers(any())).thenReturn(true);
		routes.forgetLegs();
		when(routing.route(any(), any(), any())).thenAnswer(call ->
			new RoutingProvider.Leg(List.of(call.getArgument(0), call.getArgument(1)), 12));
	}

	@Test
	void showsPlanner() throws Exception {
		mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(containsString("importmap")));
		mvc.perform(get("/webjars/maplibre-gl/dist/maplibre-gl.mjs")).andExpect(status().isOk());
		mvc.perform(get("/webjars/fontsource__barlow/latin-400.css")).andExpect(status().isOk());
	}

	@Test
	void browsersKeepAssetsUntilTheirContentChanges() throws Exception {
		String page = mvc.perform(get("/")).andReturn().getResponse().getContentAsString().replace("\\/", "/");
		List<String> files = Pattern.compile("\"(/(?:css|js|vendor|webjars)/[^\"]+)\"(?!:)").matcher(page).results()
			.map(match -> match.group(1)).distinct().toList();

		assertThat(files).hasSizeGreaterThan(30)
			.allSatisfy(file -> assertThat(file).matches(".+-[0-9a-f]{32}\\.(css|m?js)"))
			.anySatisfy(file -> assertThat(file).startsWith("/js/trips-"));
		for (String file : files) {
			mvc.perform(get(file)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "max-age=31536000"));
		}
	}

	@Test
	void offersOtherMaps() throws Exception {
		mvc.perform(get("/")).andExpect(status().isOk())
			.andExpect(content().string(containsString("/cycling/{z}/{x}/{y}.png\"")))
			.andExpect(content().string(containsString("mapterhorn.com/{z}/{x}/{y}.webp\"")));
		mvc.perform(get("/vendor/maplibre-contour-0.2.0/index.mjs")).andExpect(status().isOk());
	}

	@Test
	void satelliteImageIsVisibleButDisabledByDefault() throws Exception {
		mvc.perform(get("/")).andExpect(status().isOk())
			.andExpect(content().string(containsString("value=\"satellite\" disabled=\"disabled\"")))
			.andExpect(content().string(not(containsString("World_Imagery"))));
	}

	@Test
	void showsToursOnTheSamePageAsThePlanner() throws Exception {
		mvc.perform(get("/touren")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"tours\"")))
			.andExpect(content().string(containsString("id=\"map\"")))
			.andExpect(content().string(containsString("Noch keine Tour geplant.")));
		mvc.perform(get("/")).andExpect(content().string(containsString("data-view=\"planner\"")));
	}

	@Test
	void showsImportOnTheSamePageAsThePlanner() throws Exception {
		mvc.perform(get("/import")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"import\"")))
			.andExpect(content().string(containsString("<title>Dateien importieren")))
			.andExpect(content().string(containsString("action=\"/touren/import\"")));
	}

	@Test
	void tellsSurfacesOfRoutesAndTours() throws Exception {
		doAnswer(call -> new RoutingProvider.Leg(List.of(call.getArgument(0), call.getArgument(1)), 0,
			List.of(new SurfaceSection(Surface.SAND, 0, 5000), new SurfaceSection(Surface.GRASS, 5000, 11_000))))
			.when(routing).route(any(), any(), any());
		mvc.perform(post("/api/routes").contentType(MediaType.APPLICATION_JSON).content("""
				{"mode": "A_TO_B", "profile": "GRAVEL_FAST", "waypoints": [{"lon": 8.0, "lat": 49.0}, {"lon": 8.0, "lat": 49.1}]}"""))
			.andExpect(jsonPath("$.surfaces[0].surface").value("SAND")).andExpect(jsonPath("$.surfaces[1].toMeters").value(11_000));
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal", "A_TO_B")))
			.andExpect(status().isOk());
		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.surfaces.length()").value(2))
			.andExpect(jsonPath("$.surfaces[1].surface").value("GRASS"));
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("id=\"tour-surfaces\"")));
	}

	@Test
	void plansWithMountainBike() throws Exception {
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON)
				.content(TOUR.formatted("Königstuhl", "A_TO_B").replaceFirst("\"profile\": *\"\\w+\"", "\"profile\": \"MTB_HARD\"")))
			.andExpect(status().isOk());

		assertThat(jdbc.sql("select bike from tour").query(String.class).single()).isEqualTo("MTB");
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("· MTB, schwer")));
	}

	@Test
	void tellsThatSurfacesOfImportedLinesHaveToBeFound() throws Exception {
		jdbc.sql("""
				insert into recording (user_id, name, bike, coordinates, simplified, distance_meters, ascent_meters, content_hash)
				select id, 'Fahrt', 'ROAD', '[[8,49],[8,49.1]]', '[[8,49],[8,49.1]]', 11000, 0, 'hash' from app_user order by id limit 1""").update();
		mvc.perform(get("/api/recordings/1")).andExpect(jsonPath("$.surfaces").value(nullValue()));
		mvc.perform(get("/api/recordings/1/surfaces")).andExpect(status().isOk()).andExpect(jsonPath("$.surfaces").value(nullValue()));
		mvc.perform(get("/api/recordings/2/surfaces")).andExpect(status().isNotFound());
		mvc.perform(get("/api/tours/1/surfaces")).andExpect(status().isNotFound());
		mvc.perform(get("/aufzeichnungen/1")).andExpect(content().string(containsString("id=\"tour-surfaces\"")));
	}

	@Test
	void savesLoadsUpdatesExportsAndDeletesTour() throws Exception {
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal", "A_TO_B")))
			.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(1));

		mvc.perform(get("/api/tours/1"))
			.andExpect(jsonPath("$.name").value("Albtal"))
			.andExpect(jsonPath("$.waypoints[1].poiId").value("node/2"))
			.andExpect(jsonPath("$.waypointPois[0].name").value("Bäcker"))
			.andExpect(jsonPath("$.waypointPois[0].type").value("BAKERY"))
			.andExpect(jsonPath("$.pois[0].id").value("node/1"))
			.andExpect(jsonPath("$.pois[0].website").value("https://friedhof.example"))
			.andExpect(jsonPath("$.pois[0].bikeFriendly").value(true))
			.andExpect(jsonPath("$.pois[0].tents").value(true))
			.andExpect(jsonPath("$.waypointPois[0].bikeFriendly").value(false))
			.andExpect(jsonPath("$.coordinates", hasSize(2)));

		mvc.perform(put("/api/tours/1").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal: Runde", "ROUND_TRIP")))
			.andExpect(status().isOk());
		mvc.perform(get("/api/tours/1"))
			.andExpect(jsonPath("$.mode").value("ROUND_TRIP"))
			.andExpect(jsonPath("$.coordinates", hasSize(3)));
		mvc.perform(get("/touren")).andExpect(content().string(containsString("Albtal: Runde")))
			.andExpect(content().string(containsString("data-path=\"/touren/1\"")))
			.andExpect(content().string(containsString("22,2 km")));
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("data-view=\"tours\"")))
			.andExpect(content().string(containsString("/touren/1/bearbeiten")))
			.andExpect(content().string(containsString("Vorgemerkt (1)")))
			.andExpect(content().string(containsString("id=\"tour-pois\"")));
		mvc.perform(get("/touren/1/bearbeiten")).andExpect(content().string(containsString("data-view=\"planner\"")));

		mvc.perform(get("/api/tours/lines"))
			.andExpect(jsonPath("$.features", hasSize(1)))
			.andExpect(jsonPath("$.features[0].id").value(1))
			.andExpect(jsonPath("$.features[0].properties.color").value(0))
			.andExpect(jsonPath("$.features[0].properties.name").value("Albtal: Runde"))
			.andExpect(jsonPath("$.features[0].properties.distance").isNumber())
			.andExpect(jsonPath("$.features[0].geometry.coordinates[1][1]").value(49.1));

		mvc.perform(get("/touren/1/gpx"))
			.andExpect(header().string("Content-Disposition", containsString("Albtal_")))
			.andExpect(content().string(containsString("<trkpt lat=\"49.1\" lon=\"8.0\"")))
			.andExpect(content().string(containsString("<wpt lat=\"49.05\" lon=\"8.01\"><name>Friedhof</name>")));

		mvc.perform(get("/touren/1/fit"))
			.andExpect(header().string("Content-Disposition", containsString(".fit")))
			.andExpect(content().string(containsString(".FIT")))
			.andExpect(content().string(containsString("Friedhof, 730 m abseits")));

		mvc.perform(post("/touren/1/delete")).andExpect(redirectedUrl("/touren"));
		mvc.perform(get("/touren/1")).andExpect(status().isNotFound());
		mvc.perform(get("/touren/1/bearbeiten")).andExpect(status().isNotFound());
	}

	@Test
	void toursHaveTheirOwnSpeedOrThatOfTheBike() throws Exception {
		String tour = TOUR.formatted("Albtal", "A_TO_B");
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(tour)).andExpect(status().isOk());
		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.speed").value(nullValue()));
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("Bei 18 km/h")));

		settings.update(USER.id(), new Settings(5, 500, 3, 25, 20, 13));
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("Bei 20 km/h")));
		assertThat(secondsOfCourse()).isBetween(1996, 2006);

		mvc.perform(put("/api/tours/1").contentType(MediaType.APPLICATION_JSON)
			.content(tour.replaceFirst("\\{", "{\"speed\": 22.5, "))).andExpect(status().isOk());
		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.speed").value(22.5));
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("Bei 22,5 km/h")))
			.andExpect(content().string(containsString("30 min")));
		assertThat(secondsOfCourse()).isBetween(1774, 1784);

		mvc.perform(put("/api/tours/1").contentType(MediaType.APPLICATION_JSON)
			.content(tour.replaceFirst("\\{", "{\"speed\": 100, "))).andExpect(status().isBadRequest());
	}

	/** From the time in the header of the FIT file to the event at its end. */
	private int secondsOfCourse() throws Exception {
		byte[] file = mvc.perform(get("/touren/1/fit")).andReturn().getResponse().getContentAsByteArray();
		ByteBuffer buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
		return buffer.getInt(file.length - 9) - buffer.getInt(40);
	}

	@Test
	void savesTheDaysOfATrip() throws Exception {
		String trip = """
			{"name": "Zum Bodensee", "mode": "MULTI_DAY", "profile": "ROAD_QUIET",
			 "limits": {"distanceMeters": 90000, "ascentMeters": 900},
			 "waypoints": [{"lon": 8.0, "lat": 49.0}, {"lon": 8.0, "lat": 48.9},
			  {"lon": 8.0, "lat": 48.8, "poiId": "node/3", "nights": 2}, {"lon": 8.0, "lat": 48.5, "nights": 1},
			  {"lon": 8.0, "lat": 48.0}],
			 "waypointPois": [{"id": "node/3", "type": "HOTEL", "name": "Gasthof Linde", "lon": 8.0, "lat": 48.8}],
			 "pois": []}""";

		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(trip)).andExpect(status().isOk());

		mvc.perform(get("/api/tours/1"))
			.andExpect(jsonPath("$.mode").value("MULTI_DAY"))
			.andExpect(jsonPath("$.limits.distanceMeters").value(90000))
			.andExpect(jsonPath("$.limits.ascentMeters").value(900))
			.andExpect(jsonPath("$.waypoints[1].nights").value(0))
			.andExpect(jsonPath("$.waypoints[2].nights").value(2));
		mvc.perform(get("/touren/1/gpx"))
			.andExpect(content().string(containsString("<wpt lat=\"48.8\" lon=\"8.0\"><name>Gasthof Linde</name>")))
			.andExpect(content().string(containsString("bernachtung</name><sym>Lodging</sym>")));
		mvc.perform(get("/touren/1/fit")).andExpect(content().string(containsString("Gasthof Linde")));

		// another kind of route has no days
		mvc.perform(put("/api/tours/1").contentType(MediaType.APPLICATION_JSON).content(trip.replace("MULTI_DAY", "A_TO_B")))
			.andExpect(status().isOk());
		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.limits").value(nullValue()));
	}

	@Test
	void routesTellTheAscentOfEachLeg() throws Exception {
		mvc.perform(post("/api/routes").contentType(MediaType.APPLICATION_JSON).content("""
				{"mode": "MULTI_DAY", "profile": "ROAD_QUIET",
				 "waypoints": [{"lon": 8, "lat": 49}, {"lon": 8, "lat": 49.1, "nights": 1}, {"lon": 8, "lat": 49.2}]}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.legAscents", hasSize(2)))
			.andExpect(jsonPath("$.waypointDistances", hasSize(3)));
	}

	@Test
	void aRouteCanBeStoppedAlsoBeforeItArrives() throws Exception {
		String route = """
			{"id": "%s", "mode": "A_TO_B", "profile": "ROAD_QUIET", "waypoints": [{"lon": 8, "lat": 49}, {"lon": 8, "lat": 49.1}]}""";
		mvc.perform(delete("/api/routes/abc")).andExpect(status().isOk());

		mvc.perform(post("/api/routes").contentType(MediaType.APPLICATION_JSON).content(route.formatted("abc"))).andExpect(status().isConflict());
		mvc.perform(post("/api/routes").contentType(MediaType.APPLICATION_JSON).content(route.formatted("def"))).andExpect(status().isOk());
		mvc.perform(delete("/api/routes/" + "x".repeat(65))).andExpect(status().isBadRequest());
	}

	@Test
	void explainsMissingRoute() throws Exception {
		doThrow(RoutingException.noRoute("Kein Weg gefunden.")).when(routing).route(any(), any(), any());

		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("X", "A_TO_B")))
			.andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value("Kein Weg gefunden."));
	}

	@Test
	void rejectsInvalidInput() throws Exception {
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted(" ", "A_TO_B")))
			.andExpect(status().isBadRequest());
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("X", "IMPORTED")))
			.andExpect(status().isBadRequest());
	}

	@Test
	void importsRidesIntoHeatmapAndSkipsDuplicates() throws Exception {
		mvc.perform(get("/api/heatmap")).andExpect(jsonPath("$.features", hasSize(0)));

		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "2026-05-01T10:00:00Z"))
				.file(gpx("b.gpx", "2026-05-02T10:00:00Z")).file(gpx("c.gpx", "2026-05-02T10:00:00Z"))
				.file(new MockMultipartFile("files", "broken.gpx", null, "broken".getBytes())).param("types", "RIDDEN,RIDDEN,RIDDEN,RIDDEN").param("bikes", "ROAD,ROAD,ROAD,ROAD"))
			.andExpect(redirectedUrl("/aufzeichnungen"))
			.andExpect(flash().attribute("importResult",
				new de.wegelust.importing.ImportService.ImportResult(List.of(), List.of(1L, 2L), 1, 0, List.of("broken.gpx"), List.of())));

		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(containsString("Fr., 01.05.")))
			.andExpect(content().string(containsString("Mai 2026")))
			.andExpect(content().string(containsString("data-path=\"/aufzeichnungen/1\"")))
			.andExpect(content().string(containsString("50 hm")));
		mvc.perform(get("/api/heatmap")).andExpect(jsonPath("$.features[0].properties.level").value(2));

		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features", hasSize(0)));
		mvc.perform(get("/api/recordings/lines"))
			.andExpect(jsonPath("$.features", hasSize(1)))
			.andExpect(jsonPath("$.features[0].properties.name").value("Runde"))
			.andExpect(jsonPath("$.features[0].properties.rides[0]").value(2))
			.andExpect(jsonPath("$.features[0].properties.rides[1]").value(1));
		// known since the lines have been asked for
		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(containsString("2 Fahrten")))
			.andExpect(content().string(containsString("data-way=\"/aufzeichnungen/2\"")))
			// not once more on its own
			.andExpect(content().string(not(matchesPattern("(?s).*data-path=\"/aufzeichnungen/2\".*data-path=\"/aufzeichnungen/2\".*"))))
			.andExpect(content().string(containsString("data-path=\"/aufzeichnungen/1\"")));
		mvc.perform(get("/api/recordings/1")).andExpect(jsonPath("$.coordinates[1][2]").value(150));
		mvc.perform(get("/aufzeichnungen/1")).andExpect(content().string(containsString("enthält keine Zeiten")));

		mvc.perform(post("/aufzeichnungen/1/delete")).andExpect(redirectedUrl("/aufzeichnungen"));
		mvc.perform(get("/api/recordings/1")).andExpect(status().isNotFound());
		mvc.perform(get("/aufzeichnungen/1")).andExpect(status().isNotFound());
		mvc.perform(get("/api/heatmap")).andExpect(jsonPath("$.features[0].properties.level").value(1));
	}

	@Test
	void tellsWhichRidesFollowedATour() throws Exception {
		mvc.perform(multipart("/touren/import").file(gpx("plan.gpx", "")).param("types", "PLANNED").param("bikes", "ROAD"));
		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features[0].properties.rides").value(0));
		mvc.perform(get("/touren/1/fahrten")).andExpect(content().string(containsString("Noch nicht gefahren.")));

		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "2026-05-01T10:00:00Z")).param("types", "RIDDEN").param("bikes", "ROAD"));
		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features[0].properties.rides").value(1));
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("data-related=\"/touren/1/fahrten\"")));
		mvc.perform(get("/touren/1/fahrten")).andExpect(status().isOk())
			.andExpect(content().string(containsString("Fahrten (1)")))
			.andExpect(content().string(containsString("data-path=\"/aufzeichnungen/1\"")))
			.andExpect(content().string(not(containsString("<html"))));
		mvc.perform(get("/aufzeichnungen/1")).andExpect(content().string(containsString("data-related=\"/aufzeichnungen/1/touren\"")));
		mvc.perform(get("/aufzeichnungen/1/touren")).andExpect(content().string(containsString("data-path=\"/touren/1\"")));

		mvc.perform(post("/touren/1/delete"));
		mvc.perform(get("/aufzeichnungen/1/touren")).andExpect(status().isOk())
			.andExpect(content().string(not(containsString("<details"))));
		mvc.perform(get("/touren/1/fahrten")).andExpect(status().isNotFound());
	}

	@Test
	void linesFollowChangesOfTours() throws Exception {
		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features", hasSize(0)));
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal", "A_TO_B")));
		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features[0].geometry.coordinates", hasSize(2)));
		mvc.perform(put("/api/tours/1").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal", "ROUND_TRIP")));
		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features[0].geometry.coordinates", hasSize(3)));
		mvc.perform(post("/touren/1/details").param("name", "Neu"));
		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features[0].properties.name").value("Neu"));
		mvc.perform(post("/touren/1/delete"));
		mvc.perform(get("/api/tours/lines")).andExpect(jsonPath("$.features", hasSize(0)));
	}

	@Test
	void linesAreOnlySentAgainAfterAChange() throws Exception {
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal", "A_TO_B")));
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "2026-05-01T10:00:00Z")).param("types", "RIDDEN").param("bikes", "ROAD"));

		for (String kind : List.of("tours", "recordings")) {
			boolean planned = kind.equals("tours");
			String url = "/api/" + kind + "/lines";
			String known = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag");
			mvc.perform(get(url).header("If-None-Match", known)).andExpect(status().isNotModified()).andExpect(content().string(""));

			mvc.perform(planned ? post("/touren/1/details").param("name", "Neu")
				: post("/aufzeichnungen/2/details").param("name", "Neu").param("bike", "ROAD")).andExpect(status().is3xxRedirection());

			String renamed = mvc.perform(get(url).header("If-None-Match", known)).andExpect(status().isOk())
				.andExpect(jsonPath("$.features[0].properties.name").value("Neu")).andReturn().getResponse().getHeader("ETag");
			mvc.perform(multipart("/touren/import").file(gpx("b.gpx", planned ? "2026-05-02T10:00:00Z" : "2026-05-03T10:00:00Z"))
				.param("types", "RIDDEN").param("bikes", "ROAD"));
			mvc.perform(get(url).header("If-None-Match", renamed)).andExpect(status().isOk());
		}
	}

	@Test
	void heatmapCanBeLimitedToABike() throws Exception {
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "2026-05-01T10:00:00Z"))
			.file(gpx("b.gpx", "2026-05-02T10:00:00Z")).param("types", "RIDDEN,RIDDEN").param("bikes", "ROAD,GRAVEL"));

		mvc.perform(get("/api/heatmap")).andExpect(jsonPath("$.features[0].properties.level").value(2));
		mvc.perform(get("/api/heatmap?bike=ROAD")).andExpect(jsonPath("$.features[0].properties.level").value(1));
		mvc.perform(get("/api/heatmap?bike=GRAVEL")).andExpect(jsonPath("$.features[0].properties.level").value(1));
		mvc.perform(get("/api/heatmap?bike=OTHER")).andExpect(status().isBadRequest());
		mvc.perform(get("/aufzeichnungen/2")).andExpect(content().string(containsString("· Gravel")));

		mvc.perform(post("/aufzeichnungen/2/details").param("name", "Runde").param("bike", "ROAD")).andExpect(redirectedUrl("/aufzeichnungen/2"));
		mvc.perform(get("/api/heatmap?bike=ROAD")).andExpect(jsonPath("$.features[0].properties.level").value(2));
		mvc.perform(get("/api/heatmap?bike=GRAVEL")).andExpect(jsonPath("$.features", hasSize(0)));
	}

	@Test
	void importedPlansKnowTheirBike() throws Exception {
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "")).param("types", "PLANNED"))
			.andExpect(status().isBadRequest());
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "")).param("types", "PLANNED").param("bikes", "GRAVEL"));

		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("data-bike=\"GRAVEL\"")));
		mvc.perform(post("/touren/1/details").param("name", "Runde").param("bike", "ROAD")).andExpect(redirectedUrl("/touren/1"));
		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("data-bike=\"ROAD\"")));

		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal", "A_TO_B")));
		mvc.perform(get("/touren/2")).andExpect(content().string(containsString("data-bike=\"GRAVEL\"")));
		mvc.perform(post("/touren/2/details").param("name", "Neu").param("bike", "ROAD")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/tours/2")).andExpect(jsonPath("$.name").value("Albtal"));
		mvc.perform(post("/touren/2/details").param("name", "Neu")).andExpect(redirectedUrl("/touren/2"));
		mvc.perform(get("/api/tours/2")).andExpect(jsonPath("$.name").value("Neu"));
	}

	@Test
	void importedPlansKeepTheirLineAndAreNotPartOfTheHeatmap() throws Exception {
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "")).param("types", "PLANNED").param("bikes", "ROAD"))
			.andExpect(redirectedUrl("/touren/1"));

		mvc.perform(get("/api/heatmap")).andExpect(jsonPath("$.features", hasSize(0)));
		mvc.perform(put("/api/tours/1").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Neu", "A_TO_B")))
			.andExpect(status().isBadRequest());
		mvc.perform(get("/touren/1/bearbeiten")).andExpect(redirectedUrl("/touren/1"));

		mvc.perform(post("/touren/1/details").param("name", " Neu ")).andExpect(redirectedUrl("/touren/1"));
		mvc.perform(post("/touren/1/details").param("name", " ")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.name").value("Neu"))
			.andExpect(jsonPath("$.mode").value("IMPORTED"))
			.andExpect(jsonPath("$.coordinates[1][1]").value(49.008));
	}

	@Test
	void showsTimesPausesAndClimbsOfARide() throws Exception {
		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "ride.gpx", null, RIDE.getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD")).andExpect(redirectedUrl("/aufzeichnungen/1"));

		mvc.perform(get("/aufzeichnungen/1")).andExpect(status().isOk())
			.andExpect(content().string(containsString("12:00–12:16 Uhr")))
			.andExpect(content().string(containsString("Pausen (1)")))
			.andExpect(content().string(containsString("ab 12:03 Uhr")))
			.andExpect(content().string(containsString("Anstiege (1)")))
			.andExpect(content().string(containsString("Ø 6 %")));
		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(containsString("6 min")));

		mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
			{"pauseMinutes": 11, "climbMinLengthMeters": 500, "climbMinGradientPercent": 7.5, "roadSpeed": 25, "gravelSpeed": 18, "mtbSpeed": 13}""")).andExpect(status().isOk());
		mvc.perform(get("/aufzeichnungen/1"))
			.andExpect(content().string(containsString("Keine Pause ab 11 min.")))
			.andExpect(content().string(containsString("Kein Anstieg ab 500 m Länge und 7,5 % im Schnitt.")));
	}

	@Test
	void plannedRoutesHaveClimbsAccordingToTheSettings() throws Exception {
		doReturn(new RoutingProvider.Leg(List.of(new Coordinate(8, 49, 100.0), new Coordinate(8, 49.009, 150.0)), 50))
			.when(routing).route(any(), any(), any());
		String route = """
			{"mode": "A_TO_B", "profile": "ROAD_QUIET", "waypoints": [{"lon": 8, "lat": 49}, {"lon": 8, "lat": 49.009}]}""";

		mvc.perform(post("/api/routes").contentType(MediaType.APPLICATION_JSON).content(route)).andExpect(status().isOk())
			.andExpect(jsonPath("$.climbs", hasSize(1)))
			.andExpect(jsonPath("$.slopes[0].level").value(1));

		settings.update(USER.id(), new Settings(5, 500, 7.5, 25, 18, 13));
		mvc.perform(post("/api/routes").contentType(MediaType.APPLICATION_JSON).content(route))
			.andExpect(jsonPath("$.climbs", hasSize(0)));
	}

	@Test
	void keepsTheUploadedFile() throws Exception {
		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "ride.gpx", null, RIDE.getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD"));

		mvc.perform(get("/aufzeichnungen/1/gpx")).andExpect(status().isOk())
			.andExpect(header().string("Content-Disposition", containsString("Bergfahrt.gpx")))
			.andExpect(content().bytes(RIDE.getBytes()));
	}

	@Test
	void aNewRouteCanFollowARide() throws Exception {
		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "ride.gpx", null, RIDE.getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD"));
		mvc.perform(post("/aufzeichnungen/1/details").param("name", "Hausberg").param("bike", "TOURING")).andExpect(redirectedUrl("/aufzeichnungen/1"));

		mvc.perform(get("/aufzeichnungen/1")).andExpect(content().string(containsString("href=\"/aufzeichnungen/1/planen\"")));
		mvc.perform(get("/aufzeichnungen/1/planen")).andExpect(content().string(containsString("data-view=\"planner\"")));
		mvc.perform(post("/api/recordings/1/draft")).andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Hausberg"))
			.andExpect(jsonPath("$.mode").value("A_TO_B"))
			.andExpect(jsonPath("$.profile").value("GRAVEL_FAST"))
			.andExpect(jsonPath("$.waypoints", hasSize(greaterThan(1))))
			.andExpect(jsonPath("$.original", hasSize(greaterThan(1))));
		// nothing is stored before the user does that
		mvc.perform(get("/api/tours/1")).andExpect(status().isNotFound());
	}

	@Test
	void aNewRouteCanFollowAnImportedOne() throws Exception {
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "")).param("types", "PLANNED").param("bikes", "GRAVEL"));

		mvc.perform(get("/touren/1")).andExpect(content().string(containsString("href=\"/touren/1/planen\"")));
		mvc.perform(get("/touren/1/planen")).andExpect(content().string(containsString("data-view=\"planner\"")));
		mvc.perform(post("/api/tours/1/draft")).andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value(endsWith(" (neu)")))
			.andExpect(jsonPath("$.profile").value("GRAVEL_FAST"));

		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(TOUR.formatted("Albtal", "A_TO_B")));
		mvc.perform(get("/touren/2")).andExpect(content().string(not(containsString("/planen"))));
		mvc.perform(get("/touren/2/planen")).andExpect(redirectedUrl("/touren/2"));
		mvc.perform(post("/api/tours/2/draft")).andExpect(status().isBadRequest());
	}

	@Test
	void importsRidesAndPlansTogether() throws Exception {
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "")).file(gpx("b.gpx", "2026-05-01T10:00:00Z"))
				.param("types", "PLANNED,RIDDEN").param("bikes", "ROAD,ROAD"))
			.andExpect(redirectedUrl("/touren"))
			.andExpect(flash().attribute("importResult",
				new de.wegelust.importing.ImportService.ImportResult(List.of(1L), List.of(1L), 0, 0, List.of(), List.of())));
		mvc.perform(multipart("/touren/import").file(gpx("a.gpx", "")).param("types", "PLANNED,RIDDEN").param("bikes", "ROAD,ROAD"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void previewsAFileAndImportsItWithItsPlaces() throws Exception {
		byte[] file = RIDE.replace("<gpx>", "<gpx><wpt lat='49.001' lon='8.001'><name>Gipfel</name></wpt>").getBytes();

		mvc.perform(multipart("/api/import/preview").file(new MockMultipartFile("file", "ride.gpx", null, file)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.trackCount").value(1))
			.andExpect(jsonPath("$.name").value("Bergfahrt"))
			.andExpect(jsonPath("$.type").value("RIDDEN"))
			.andExpect(jsonPath("$.coordinates", hasSize(4)))
			.andExpect(jsonPath("$.slopes[0].level").value(1))
			.andExpect(jsonPath("$.climbs", hasSize(1)))
			.andExpect(jsonPath("$.pois[0].name").value("Gipfel"));
		mvc.perform(get("/api/recordings/1")).andExpect(status().isNotFound());

		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "ride.gpx", null, file))
			.param("types", "PLANNED").param("bikes", "ROAD").param("name", " Hausberg ")).andExpect(redirectedUrl("/touren/1"));
		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.name").value("Hausberg"))
			.andExpect(jsonPath("$.pois[0].type").value("OTHER"));
		mvc.perform(get("/touren/1/gpx")).andExpect(content().string(containsString("<name>Gipfel</name>")));
	}

	@Test
	void explainsWhyAFileHasNoPreview() throws Exception {
		mvc.perform(multipart("/api/import/preview").file(new MockMultipartFile("file", "a.gpx", null, "broken".getBytes())))
			.andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(containsString("keine lesbare")));
		mvc.perform(multipart("/api/import/preview").file(new MockMultipartFile("file", "a.gpx", null, "<gpx/>".getBytes())))
			.andExpect(status().isUnprocessableContent());
	}

	@Test
	void showsAndChecksSettings() throws Exception {
		mvc.perform(get("/einstellungen/allgemein")).andExpect(redirectedUrl("/einstellungen/touren"));
		mvc.perform(get("/einstellungen/touren")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"tour-settings\"")))
			.andExpect(content().string(containsString("name=\"pauseMinutes\"")));
		mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
			{"pauseMinutes": 0, "climbMinLengthMeters": 500, "climbMinGradientPercent": 3, "roadSpeed": 25, "gravelSpeed": 18, "mtbSpeed": 13}""")).andExpect(status().isBadRequest());
	}

	@Test
	void remembersWhatHasBeenChosen() throws Exception {
		String trip = """
			{"start": {"lon": 8.4, "lat": 49.0, "label": "Karlsruhe"}, "destination": null, "days": 6, "restDays": 1,
			 "limits": {"distanceMeters": 80000, "ascentMeters": 1200}, "lodgingTypes": ["HOTEL"],
			 "lodgingDistanceMeters": 1000, "supply": true, "supplyTypes": [], "supplyDistanceMeters": 300,
			 "supplyGapMeters": 30000}""";
		assertThat(remembered.get(USER.id()).map().hillshadingOpacity()).isEqualTo(50);
		remember("map", """
			{"baseMap": "SATELLITE", "cycleRoutes": true, "cycleRoutesOpacity": 80, "mtbTrails": true, "mtbTrailsOpacity": 70, "hillshading": false,
			 "hillshadingOpacity": 45, "contours": true, "contoursOpacity": 10, "terrain": true, "heatmap": "GRAVEL"}""");
		remember("trip", trip);
		assertThat(remembered.get(USER.id()).achievements().animation()).isTrue();
		assertThat(remembered.get(USER.id()).supply())
			.isEqualTo(new Remembered.SupplyChoice(false, Set.of(PoiType.SUPERMARKET, PoiType.BAKERY, PoiType.DRINKING_WATER),
				List.of(new Remembered.Stop(30, null, false))));
		assertThat(remembered.get(USER.id()).loop())
			.isEqualTo(new Remembered.LoopForm(60_000, 30_000, 5_000, null, 100, Criteria.Ways.MANY_NEW));
		remember("supply", """
			{"visible": true, "types": ["ICE_CREAM"], "stops": [{"km": 40, "type": "CAFE", "moved": true}, {"km": 60, "type": null, "moved": true}]}""");
		remember("loop", """
			{"distanceMeters": 80000, "mtbDistanceMeters": 25000, "distanceToleranceMeters": 10000, "ascentMeters": 900,
			 "ascentToleranceMeters": 200, "ways": "NEW"}""");
		remember("achievements", "{\"animation\": false}");

		assertThat(remembered.get(USER.id())).isEqualTo(new Remembered(
			new Remembered.MapChoice(Remembered.BaseMap.SATELLITE, true, 80, true, 70, false, 45, true, 10, true, Remembered.Heatmap.GRAVEL),
			new Remembered.TripForm(new Remembered.Place(8.4, 49.0, "Karlsruhe"), null, 6, 1, new DayLimits(80_000, 1200),
				Set.of(PoiType.HOTEL), 1000, true, Set.of(), 300, 30_000),
			new Remembered.SupplyChoice(true, Set.of(PoiType.ICE_CREAM),
				List.of(new Remembered.Stop(40, PoiType.CAFE, true), new Remembered.Stop(60, null, true))),
			new Remembered.LoopForm(80_000, 25_000, 10_000, 900, 200, Criteria.Ways.NEW), new Remembered.AchievementChoice(false)));
		mvc.perform(get("/")).andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(content().string(containsString("&quot;baseMap&quot;:&quot;SATELLITE&quot;")));
	}

	private void remember(String part, String values) throws Exception {
		mvc.perform(put("/api/remembered/" + part).contentType(MediaType.APPLICATION_JSON).content(values))
			.andExpect(status().isOk());
	}

	@Test
	void rejectsInvalidValuesToRemember() throws Exception {
		mvc.perform(put("/api/remembered/map").contentType(MediaType.APPLICATION_JSON).content("{\"baseMap\": \"MOON\"}"))
			.andExpect(status().isBadRequest());
		mvc.perform(put("/api/remembered/map").contentType(MediaType.APPLICATION_JSON).content("""
				{"baseMap": "STANDARD", "cycleRoutes": true, "cycleRoutesOpacity": 100, "mtbTrails": false, "mtbTrailsOpacity": 100, "hillshading": true,
				 "hillshadingOpacity": 0, "contours": true, "contoursOpacity": 100, "terrain": false, "heatmap": "OFF"}"""))
			.andExpect(status().isBadRequest());
	}

	@Test
	void rejectsStopsOutsideOfAnyRoundTrip() throws Exception {
		mvc.perform(put("/api/remembered/supply").contentType(MediaType.APPLICATION_JSON).content("""
				{"visible": true, "types": [], "stops": [{"km": 0, "type": "CAFE", "moved": true}]}"""))
			.andExpect(status().isBadRequest());
	}

	@Test
	void achievementsCoverTheListOfRides() throws Exception {
		mvc.perform(get("/api/achievements")).andExpect(status().isOk())
			.andExpect(jsonPath("$.rides").value(0)).andExpect(jsonPath("$.mountains").isEmpty());
		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(not(containsString("id=\"achievements-box\""))));

		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "ride.gpx", null, RIDE.getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD"));

		mvc.perform(get("/api/achievements")).andExpect(jsonPath("$.rides").value(1));
		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(containsString("id=\"achievements-box\"")))
			.andExpect(content().string(containsString("href=\"/erfolge\"")));
		mvc.perform(get("/erfolge")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"tours\"")))
			.andExpect(content().string(containsString("id=\"achievements-box\"")));
	}

	@Test
	void listOfRidesContainsTheAchievementsThatAreKnown() throws Exception {
		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "ride.gpx", null, RIDE.getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD"));
		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(not(containsString("data-achievements="))));

		mvc.perform(get("/api/achievements")).andExpect(status().isOk());

		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(containsString("data-achievements=\"{&quot;title&quot;")))
			.andExpect(content().string(not(containsString("data-outdated"))));

		mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "other.gpx", null,
				RIDE.replace("2026-05-01", "2026-05-02").getBytes()))
			.param("types", "RIDDEN").param("bikes", "ROAD"));
		mvc.perform(get("/aufzeichnungen")).andExpect(content().string(containsString("data-achievements=")))
			.andExpect(content().string(containsString("data-outdated=\"true\"")));
	}

	@Test
	void settingsLeadToTheirPages() throws Exception {
		mvc.perform(get("/einstellungen")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"settings\"")))
			.andExpect(content().string(containsString("href=\"/einstellungen/karte\"")))
			.andExpect(content().string(containsString("href=\"/einstellungen/touren\"")))
			.andExpect(content().string(containsString("href=\"/einstellungen/fahrrad\"")))
			.andExpect(content().string(containsString("href=\"/einstellungen/hilfe\"")));
		mvc.perform(get("/einstellungen/fahrrad")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"equipment\"")))
			.andExpect(content().string(containsString("href=\"/einstellungen/fahrrad\" aria-current=\"page\"")));
	}

	@Test
	void importLeadsToTheInstructionsForKomoot() throws Exception {
		mvc.perform(get("/import")).andExpect(status().isOk())
			.andExpect(content().string(containsString("href=\"/import/komoot\"")))
			.andExpect(content().string(not(containsString("href=\"/import/komoot\" aria-current"))));
		mvc.perform(get("/import/komoot")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"komoot-export\"")))
			.andExpect(content().string(containsString("href=\"/import/komoot\" aria-current=\"page\"")));
		mvc.perform(get("/import/komoot/touren")).andExpect(redirectedUrl("/import"));
	}

	@Test
	void scrollingZoomsUnlessTheUserHasChosenToMoveTheMap() throws Exception {
		mvc.perform(get("/")).andExpect(content().string(containsString("data-scrolling=\"ZOOM\"")));

		mvc.perform(put("/api/settings/map").contentType(MediaType.APPLICATION_JSON).content("{\"scrolling\": \"MOVE\", \"mapStyle\": \"CYCLING\"}"))
			.andExpect(status().isOk());
		mvc.perform(put("/api/settings/map").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest());

		assertThat(settings.getMap(USER.id()).scrolling()).isEqualTo(MapSettings.Scrolling.MOVE);
		assertThat(settings.get(USER.id())).isEqualTo(Settings.DEFAULTS);
		mvc.perform(get("/")).andExpect(content().string(containsString("data-scrolling=\"MOVE\"")));
		mvc.perform(get("/einstellungen/karte")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"map-settings\"")))
			.andExpect(content().string(containsString(">Angepasst</span>")));
	}

	@Test
	void mapIsForBikesUnlessTheUserHasChosenTheClassicOne() throws Exception {
		mvc.perform(get("/")).andExpect(content().string(containsString("data-map-style=\"CYCLING\"")));

		mvc.perform(put("/api/settings/map").contentType(MediaType.APPLICATION_JSON).content("{\"scrolling\": \"ZOOM\", \"mapStyle\": \"CLASSIC\"}"))
			.andExpect(status().isOk());
		mvc.perform(put("/api/settings/map").contentType(MediaType.APPLICATION_JSON).content("{\"scrolling\": \"ZOOM\", \"mapStyle\": \"MOON\"}"))
			.andExpect(status().isBadRequest());

		assertThat(settings.getMap(USER.id()).mapStyle()).isEqualTo(MapSettings.MapStyle.CLASSIC);
		mvc.perform(get("/")).andExpect(content().string(containsString("data-map-style=\"CLASSIC\"")));
	}

	@Test
	void settingsOfTheMapExplainHowToAllowTheLocationInEachBrowser() throws Exception {
		mvc.perform(get("/einstellungen/karte")).andExpect(status().isOk())
			.andExpect(content().string(containsString("id=\"location-allow\"")))
			.andExpect(content().string(containsString("data-browser=\"chrome\"")))
			.andExpect(content().string(containsString("data-browser=\"safari\"")))
			.andExpect(content().string(containsString("data-browser=\"firefox\"")))
			.andExpect(content().string(containsString("data-browser=\"other\"")));
	}

	@Test
	void settingsShowTheStateOfTheirPages() throws Exception {
		mvc.perform(get("/einstellungen"))
			.andExpect(content().string(not(containsString(">Angepasst</span>"))))
			.andExpect(content().string(containsString(">Noch keins</span>")))
			.andExpect(content().string(containsString("Version vom</span> <span>29.07.2026</span>")));

		settings.update(USER.id(), new Settings(5, 500, 3, 28, 18, 13));

		mvc.perform(get("/einstellungen")).andExpect(content().string(containsString(">Angepasst</span>")));
	}

	@Test
	void helpShowsHowOldTheDataIs() throws Exception {
		jdbc.sql("""
			insert into region (id, name, state, imported_at, data_from, place_count) values
			  ('help-old', 'Testland', 'DONE', now(), '2026-12-01T21:00:00Z', 1234),
			  ('help-new', 'Neuland', 'FAILED', null, null, null)""").update();
		try {
			mvc.perform(get("/einstellungen/hilfe")).andExpect(status().isOk())
				.andExpect(content().string(containsString("Testland, 1.234 POIs")))
				.andExpect(content().string(containsString(">01.12.2026</span>")))
				.andExpect(content().string(not(containsString("Neuland"))));
			mvc.perform(get("/einstellungen")).andExpect(content().string(not(containsString("Testland"))));
		} finally {
			jdbc.sql("delete from region where id like 'help-%'").update();
		}
	}

	@Test
	void tellsWhichAreasAreCovered() throws Exception {
		// not with the repository, so nobody is told that something has changed
		jdbc.sql("""
			insert into region (id, name, state, outline) values
			  ('covered-a', 'Europe › Testland', 'DONE', :outline), ('covered-b', 'Neuland', 'WAITING', null)""")
			.param("outline", "a\n1\n8 49\n9 49\n9 50\n8 50\nEND\nEND\n").update();
		events.publishEvent(new RegionsChanged());
		try {
			mvc.perform(get("/api/regions/covered")).andExpect(status().isOk())
				.andExpect(jsonPath("$.regions.length()").value(1))
				.andExpect(jsonPath("$.regions[0].name").value("Testland"))
				.andExpect(jsonPath("$.regions[0].bounds", contains(8.0, 49.0, 9.0, 50.0)))
				.andExpect(jsonPath("$.area.type").value("MultiPolygon"))
				.andExpect(jsonPath("$.area.coordinates[0][0].length()").value(5));
		} finally {
			jdbc.sql("delete from region where id like 'covered-%'").update();
			events.publishEvent(new RegionsChanged());
		}
	}

	@Test
	void tellsAdminsWhatTheSearchDoesNotKnow() throws Exception {
		// the directory of the tests, see their application.yaml
		Path data = Files.createDirectories(Path.of("target/photon/current"));
		try {
			mvc.perform(get("/verwaltung/karten").with(user(new SignedInUser(1, "admin", Role.ADMIN, false, null))))
				.andExpect(content().string(containsString("Für welche Regionen die Suche nach Orten gilt, ist nicht bekannt.")))
				.andExpect(content().string(containsString("build-search-data.sh --upload")));
			mvc.perform(get("/einstellungen")).andExpect(content().string(not(containsString("ist nicht bekannt."))))
				.andExpect(content().string(containsString("data-search-area=\"[]\"")));
		} finally {
			Files.delete(data);
		}
	}

	@Test
	void searchesPlaces() throws Exception {
		mvc.perform(post("/api/places").contentType(MediaType.APPLICATION_JSON)
				.content("{\"text\": \"49.4797, 8.4699\", \"lon\": 8.4, \"lat\": 49.0, \"zoom\": 11.5}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$[0].lon").value(8.4699)).andExpect(jsonPath("$[0].kind").value("Koordinaten"));
		mvc.perform(post("/api/places").contentType(MediaType.APPLICATION_JSON)
				.content("{\"text\": \" \", \"lon\": 8.4, \"lat\": 49.0, \"zoom\": 11.5}"))
			.andExpect(status().isBadRequest());
		mvc.perform(post("/api/places").contentType(MediaType.APPLICATION_JSON)
				.content("{\"text\": \"Mannheim\", \"lon\": 8.4, \"lat\": 49.0, \"zoom\": 11.5}"))
			.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail", containsString("Klicke stattdessen auf die Karte")));
	}

	/** Photon does not run in tests, so home is the only place that can be recognized. */
	@Test
	void suggestsHome() throws Exception {
		mvc.perform(get("/api/places/frequent")).andExpect(status().isOk())
			.andExpect(jsonPath("$.home").isEmpty()).andExpect(jsonPath("$.starts").isEmpty());
		// the last one is too old
		for (int day : List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 500)) {
			insertRide(day, 8.0);
		}
		mvc.perform(get("/api/places/frequent")).andExpect(status().isOk())
			.andExpect(jsonPath("$.home.name").value("Zuhause")).andExpect(jsonPath("$.home.label").isEmpty())
			.andExpect(jsonPath("$.home.lon").value(8.0)).andExpect(jsonPath("$.destinations").isEmpty());
		mvc.perform(get("/api/places/frequent").with(user(new SignedInUser(1, "demo", Role.DEMO, false, null))))
			.andExpect(status().isOk()).andExpect(jsonPath("$.home").isEmpty());
	}

	@Test
	void enteredHomeCountsMoreThanTheRides() throws Exception {
		mvc.perform(get("/api/home")).andExpect(status().isOk()).andExpect(jsonPath("$.source").value("UNKNOWN"));
		mvc.perform(put("/api/home").contentType(MediaType.APPLICATION_JSON).content("{\"lon\": 8.5, \"lat\": 49.0, \"address\": \"Hauptstraße 7\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.source").value("ENTERED"))
			.andExpect(jsonPath("$.place.details").value("Hauptstraße 7")).andExpect(jsonPath("$.recognized").value(false));
		for (int day = 0; day < 10; day++) {
			insertRide(day, 8.0);
		}
		mvc.perform(get("/api/places/frequent")).andExpect(jsonPath("$.home.lon").value(8.5));

		mvc.perform(delete("/api/home")).andExpect(status().isOk())
			.andExpect(jsonPath("$.source").value("RECOGNIZED")).andExpect(jsonPath("$.place.lon").value(8.0));

		mvc.perform(put("/api/home").contentType(MediaType.APPLICATION_JSON).content("{\"lon\": 8.5, \"lat\": 49.0, \"address\": \"Hauptstraße 7\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.recognized").value(true));
		assertThat(jdbc.sql("select rejected_lon from home where user_id = 1").query(Double.class).single()).isEqualTo(8.0);

		mvc.perform(put("/api/home").contentType(MediaType.APPLICATION_JSON).content("{\"lon\": 8.5, \"lat\": 49.0, \"address\": \" \"}"))
			.andExpect(status().isBadRequest());
		mvc.perform(delete("/api/home").with(user(new SignedInUser(1, "demo", Role.DEMO, false, null)))).andExpect(status().isForbidden());
	}

	private void insertRide(int daysAgo, double lon) {
		jdbc.sql("""
				insert into recording (user_id, name, bike, started_at, coordinates, simplified, distance_meters, ascent_meters, content_hash)
				values (1, 'Fahrt', 'ROAD', timestamptz '2026-06-01 10:00Z' - :days * interval '1 day', :line::jsonb, :line::jsonb, 1, 0, :hash)""")
			.param("days", daysAgo).param("line", "[[%s, 49.0], [8.1, 49.0], [%s, 49.0]]".formatted(lon, lon)).param("hash", "home" + daysAgo)
			.update();
	}

	@Test
	void helpShowsTheVersion() throws Exception {
		mvc.perform(get("/einstellungen/hilfe")).andExpect(status().isOk())
			.andExpect(content().string(containsString("data-view=\"help\"")))
			.andExpect(content().string(containsString("<dd>abc1234</dd>")))
			.andExpect(content().string(containsString(", 29.07.2026, 10:48 Uhr</dd>")));
	}

	@Test
	void helpExplainsTheDepartureAndTheWeather() throws Exception {
		mvc.perform(get("/einstellungen/hilfe")).andExpect(status().isOk())
			.andExpect(content().string(containsString("Abfahrt und Wetter</summary>")))
			.andExpect(content().string(containsString("Pausen zählen nicht mit")));
	}

	@Test
	void sharesPlacesBetweenTours() throws Exception {
		String tour = TOUR.formatted("Erste", "A_TO_B");
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON).content(tour)).andExpect(status().isOk());
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON)
			.content(tour.replace("\"Bäcker\"", "\"Backstube\""))).andExpect(status().isOk());

		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.waypointPois[0].name").value("Backstube"));
	}

	@Test
	void keepsPlacesOfDifferentFilesApart() throws Exception {
		for (String name : List.of("Gipfel", "Hof")) {
			byte[] file = """
				<gpx><wpt lat="49.0" lon="8.0"><name>%s</name></wpt><trk><trkseg><trkpt lat="49.0" lon="8.0"/>
				<trkpt lat="49.1" lon="8.%d"/></trkseg></trk></gpx>""".formatted(name, name.length()).getBytes(StandardCharsets.UTF_8);
			mvc.perform(multipart("/touren/import").file(new MockMultipartFile("files", "a.gpx", null, file))
				.param("types", "PLANNED").param("bikes", "ROAD"));
		}

		mvc.perform(get("/api/tours/1")).andExpect(jsonPath("$.pois[0].name").value("Gipfel"));
		mvc.perform(get("/api/tours/2")).andExpect(jsonPath("$.pois[0].name").value("Hof"));
	}

	@Test
	void rejectsWaypointWithUnknownPlace() throws Exception {
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON)
				.content(TOUR.formatted("Albtal", "A_TO_B").replace("\"poiId\": \"node/2\"", "\"poiId\": \"node/3\"")))
			.andExpect(status().isBadRequest());
	}

	@Test
	void findsPois() throws Exception {
		when(poiProvider.findNear(any(), any(), anyInt())).thenReturn(List.of(
			new PoiProvider.Place("node/1", PoiType.BAKERY, "Backstube", "Mo-Sa 06:00-18:00", null, false, false, new Coordinate(8.001, 49.05), 0)));

		mvc.perform(post("/api/pois/supplies").contentType(MediaType.APPLICATION_JSON).content("""
				{"coordinates": [[8, 49], [8, 49.03], [8, 49.07], [8, 49.1]], "types": ["BAKERY"]}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pois[0].name").value("Backstube"))
			.andExpect(jsonPath("$.pois[0].atRoute").value(false))
			.andExpect(jsonPath("$.pois[0].hours").value("6–18 Uhr, sonntags zu"))
			.andExpect(jsonPath("$.pois[0].times.periods[0].lines[1].days").value("So"))
			.andExpect(jsonPath("$.maxDistanceMeters").value(500));
		mvc.perform(post("/api/pois/supplies").contentType(MediaType.APPLICATION_JSON).content("""
				{"coordinates": [[8, 49], [8, 49.1]], "types": ["HOTEL"]}"""))
			.andExpect(status().isBadRequest());
	}

	@Test
	void choosesLodgingsForNights() throws Exception {
		when(poiCoverage.covers(any())).thenReturn(true);
		when(poiProvider.findNear(any(), any(), anyInt())).thenReturn(Stream.of(49.1, 49.108, 49.3, 49.31)
			.map(lat -> new PoiProvider.Place("node/" + lat, PoiType.HOTEL, "Hotel " + lat, null, null, lat == 49.108, false, new Coordinate(8.001, lat), 0))
			.toList());
		String line = "\"coordinates\": [[8, 49], [8, 49.1], [8, 49.2], [8, 49.3], [8, 49.4]]";

		mvc.perform(post("/api/pois/lodgings").contentType(MediaType.APPLICATION_JSON).content("{" + line + ", \"types\": [\"HOTEL\"]}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pois", hasSize(4)))
			.andExpect(jsonPath("$.maxDistanceMeters").value(2000))
			.andExpect(jsonPath("$.offers[0].fromKilometer").value(0))
			.andExpect(jsonPath("$.offers[0].ids[0]").value("node/49.108"));
		mvc.perform(post("/api/pois/nights").contentType(MediaType.APPLICATION_JSON).content("{" + line + """
				, "lodging": null, "nights": [{"distanceFromStart": 33400, "lon": 8.001, "lat": 49.3, "poiId": "node/49.3", "name": "Hotel 49.3"}]}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.nights[0].earlier").value("node/49.108"))
			.andExpect(jsonPath("$.nights[0].later").value(nullValue()))
			.andExpect(jsonPath("$.nights[0].alternative").value("node/49.31"))
			.andExpect(jsonPath("$.nights[0].targets[0].id").value("node/49.108"))
			.andExpect(jsonPath("$.lodgings[*].id", hasItem("node/49.108")));
		mvc.perform(post("/api/pois/nights").contentType(MediaType.APPLICATION_JSON).content("{" + line + """
				, "nights": [{"distanceFromStart": -1, "lon": 8, "lat": 49}]}"""))
			.andExpect(status().isBadRequest());
	}

	@Test
	void findsPlacesInAnArea() throws Exception {
		when(poiCoverage.covers(any())).thenReturn(true);
		when(poiProvider.findIn(any(), any(), any(), anyInt())).thenReturn(List.of(
			new PoiProvider.Place("node/1", PoiType.BAKERY, "Backstube", null, null, false, false, new Coordinate(8.001, 49.05), 0)));
		String request = """
			{"west": 8, "south": %s, "east": 8.1, "north": 49.1, "center": [8, 49], "types": ["BAKERY"]}""";

		mvc.perform(post("/api/pois/area").contentType(MediaType.APPLICATION_JSON).content(request.formatted("49")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pois[0].name").value("Backstube"))
			.andExpect(jsonPath("$.listed").value(1))
			.andExpect(jsonPath("$.more").value(false))
			.andExpect(jsonPath("$.coverage").value("ALL"));
		mvc.perform(post("/api/pois/area").contentType(MediaType.APPLICATION_JSON).content(request.formatted("50")))
			.andExpect(status().isBadRequest());
	}

	@Test
	void suggestsRoundTrips() throws Exception {
		mvc.perform(post("/api/suggestions").contentType(MediaType.APPLICATION_JSON)
				.content(SUGGESTION_REQUEST.formatted(40_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.suggestions[0].waypoints", hasSize(4)))
			.andExpect(jsonPath("$.suggestions[0].waypoints[0].lon").value(8.4))
			.andExpect(jsonPath("$.suggestions[0].supply.stops").isEmpty())
			.andExpect(jsonPath("$.suggestions[0].supply.missing[0].meters").value(20_000));
	}

	@Test
	void leadsSuggestedRoundTripsToTheirSupplies() throws Exception {
		// a bakery at every place that is searched
		when(poiProvider.findNear(any(), any(), anyInt())).thenAnswer(call -> call.<List<Coordinate>>getArgument(0).stream()
			.map(point -> new PoiProvider.Place("node/" + point.hashCode(), PoiType.BAKERY, "Backstube", null, null, false, false, point, 0))
			.toList());
		doAnswer(call -> new RoutingProvider.Leg(between(call.getArgument(0), call.getArgument(1)), 12))
			.when(routing).route(any(), any(), any());

		mvc.perform(post("/api/suggestions").contentType(MediaType.APPLICATION_JSON)
				.content(SUGGESTION_REQUEST.formatted(40_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.supplyProblem").value(nullValue()))
			.andExpect(jsonPath("$.suggestions[0].supply.missing").isEmpty())
			.andExpect(jsonPath("$.suggestions[0].supply.stops[0].name").value("Backstube"))
			.andExpect(jsonPath("$.suggestions[0].supply.alternatives[0].name").value("Backstube"))
			.andExpect(jsonPath("$.suggestions[0].waypoints[?(@.poiId)]", hasSize(greaterThan(0))))
			.andExpect(jsonPath("$.suggestions[0].surfaces[0].surface").value("UNKNOWN"));
	}

	@Test
	void plansATripWithALodgingForEachNight() throws Exception {
		// two lodgings every kilometer or so
		when(poiProvider.findNear(any(), any(), anyInt())).thenAnswer(call -> call.<List<Coordinate>>getArgument(0).stream()
			.flatMap(point -> IntStream.range(0, 2).mapToObj(i -> new PoiProvider.Place("node/" + i + point.hashCode(),
				PoiType.HOTEL, "Hotel " + i, null, null, false, false, new Coordinate(point.lon() + i * 0.01, point.lat()), 0)))
			.toList());
		doAnswer(call -> new RoutingProvider.Leg(between(call.getArgument(0), call.getArgument(1)), 12))
			.when(routing).route(any(), any(), any());

		mvc.perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content(TRIP_REQUEST.formatted(4, 90_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.problem").value(nullValue()))
			.andExpect(jsonPath("$.variants[0].goal").value("DIRECT"))
			.andExpect(jsonPath("$.variants[0].days", hasSize(3)))
			.andExpect(jsonPath("$.variants[0].days[2].number").value(4))
			.andExpect(jsonPath("$.variants[0].waypoints[?(@.nights == 2)]", hasSize(1)))
			.andExpect(jsonPath("$.variants[0].waypoints[?(@.nights > 0 && @.poiId)]", hasSize(2)))
			.andExpect(jsonPath("$.variants[0].places", hasSize(2)));
		mvc.perform(get("/api/searches/progress")).andExpect(content().json("{}"));
	}

	@Test
	void suggestsTripsThatApproachTheLimits() throws Exception {
		when(poiProvider.findNear(any(), any(), anyInt())).thenAnswer(call -> call.<List<Coordinate>>getArgument(0).stream()
			.flatMap(point -> IntStream.range(0, 2).mapToObj(i -> new PoiProvider.Place("node/" + i + point.hashCode(),
				PoiType.HOTEL, "Hotel " + i, null, null, false, false, new Coordinate(point.lon() + i * 0.01, point.lat()), 0)))
			.toList());
		// a plain with hills in the east
		doAnswer(call -> {
			List<Coordinate> line = between(call.getArgument(0), call.getArgument(1));
			double hilly = line.stream().filter(point -> point.lon() > 8.5).count() / (double) line.size();
			return new RoutingProvider.Leg(line, 1 + hilly * Geo.length(line) * 0.012);
		}).when(routing).route(any(), any(), any());

		mvc.perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content(TRIP_REQUEST.formatted(4, 100_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.variants[*].goal").value(contains("DIRECT", "LIMITS", "LIMITS", "LIMITS")))
			.andExpect(jsonPath("$.variants[0].ascentMeters").value(lessThan(200.0)))
			.andExpect(jsonPath("$.variants[1].ascentMeters").value(greaterThan(1200.0)));
	}

	@Test
	void tellsHowManyDaysATripNeeds() throws Exception {
		mvc.perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content(TRIP_REQUEST.formatted(4, 40_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.variants", hasSize(0)))
			.andExpect(jsonPath("$.problem.title").value("In 4 Tagen wird es zu weit"))
			.andExpect(jsonPath("$.problem.fittingDays").value(7));
	}

	@Test
	void neverPlansANightWithoutLodging() throws Exception {
		when(poiProvider.findNear(any(), any(), anyInt())).thenReturn(List.of());
		doAnswer(call -> new RoutingProvider.Leg(between(call.getArgument(0), call.getArgument(1)), 12))
			.when(routing).route(any(), any(), any());

		mvc.perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content(TRIP_REQUEST.formatted(4, 90_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.variants", hasSize(0)))
			.andExpect(jsonPath("$.problem.title").value("Für Nacht 1 fehlt eine Übernachtung"));
	}

	@Test
	void tellsWhereDataAboutPlacesIsMissing() throws Exception {
		when(poiCoverage.covers(any())).thenAnswer(call -> call.<Coordinate>getArgument(0).lat() < 49.05);
		mvc.perform(post("/api/pois/supplies").contentType(MediaType.APPLICATION_JSON).content("""
				{"coordinates": [[8, 49], [8, 49.03], [8, 49.07], [8, 49.1]], "types": ["BAKERY"]}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.uncovered", hasSize(1)))
			.andExpect(jsonPath("$.uncovered[0].from").value(greaterThan(7000.0)));

		doAnswer(call -> new RoutingProvider.Leg(between(call.getArgument(0), call.getArgument(1)), 12))
			.when(routing).route(any(), any(), any());
		mvc.perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content(TRIP_REQUEST.formatted(4, 90_000)))
			.andExpect(jsonPath("$.problem.title").value("Für Nacht 1 fehlen Daten"));
	}

	@Test
	void tellsWhenLodgingsCannotBeSearched() throws Exception {
		when(poiProvider.findNear(any(), any(), anyInt())).thenThrow(PoiException.tookTooLong());
		doAnswer(call -> new RoutingProvider.Leg(between(call.getArgument(0), call.getArgument(1)), 12))
			.when(routing).route(any(), any(), any());

		mvc.perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content(TRIP_REQUEST.formatted(4, 90_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.variants", hasSize(0)))
			.andExpect(jsonPath("$.problem.title").value("Übernachtungen lassen sich gerade nicht suchen"));
	}

	@Test
	void rejectsATripWithoutRiding() throws Exception {
		mvc.perform(post("/api/trips").contentType(MediaType.APPLICATION_JSON).content(TRIP_REQUEST.formatted(2, 90_000)))
			.andExpect(status().isBadRequest());
	}

	/** A straight line that is not simplified to its ends. */
	private static List<Coordinate> between(Coordinate from, Coordinate to) {
		return IntStream.rangeClosed(0, 20).mapToObj(i -> new Coordinate(
			from.lon() + (to.lon() - from.lon()) * i / 20 + (i % 20 == 0 ? 0 : i % 2 * 0.001),
			from.lat() + (to.lat() - from.lat()) * i / 20)).toList();
	}

	@Test
	void suggestsOtherWaysForAPartOfARoute() throws Exception {
		doAnswer(call -> new RoutingProvider.Leg(IntStream.rangeClosed(0, 100)
			.mapToObj(i -> Geo.between(call.getArgument(0), call.getArgument(1), i / 100.0)).toList(), 12))
			.when(routing).route(any(), any(), any());

		mvc.perform(post("/api/alternatives").contentType(MediaType.APPLICATION_JSON).content(ALTERNATIVES_REQUEST.formatted(5_000, 17_000)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.alternatives", hasSize(greaterThan(0))))
			.andExpect(jsonPath("$.alternatives[0].waypoints[0].label").value("Zuhause"))
			.andExpect(jsonPath("$.alternatives[0].waypoints[-1].label").value("Ziel"))
			.andExpect(jsonPath("$.alternatives[0].moreMeters").isNumber())
			.andExpect(jsonPath("$.alternatives[0].riddenShare").value(nullValue()));
		mvc.perform(post("/api/alternatives").contentType(MediaType.APPLICATION_JSON).content(ALTERNATIVES_REQUEST.formatted(5_000, 5_900)))
			.andExpect(status().isBadRequest());
		mvc.perform(post("/api/alternatives").contentType(MediaType.APPLICATION_JSON)
			.content(ALTERNATIVES_REQUEST.formatted(5_000, 17_000).replace("A_TO_B", "IMPORTED"))).andExpect(status().isBadRequest());
	}

	@Test
	void findsOtherWaysForASectionOfATrip() throws Exception {
		doAnswer(call -> new RoutingProvider.Leg(IntStream.rangeClosed(0, 100)
			.mapToObj(i -> Geo.between(call.getArgument(0), call.getArgument(1), i / 100.0)).toList(), 12))
			.when(routing).route(any(), any(), any());
		String request = ALTERNATIVES_REQUEST.formatted(5_000, 17_000).replace("A_TO_B", "MULTI_DAY")
			.replace("{\"lon\": 8.4, \"lat\": 49.2", "{\"lon\": 8.4, \"lat\": 49.1, \"nights\": 2}, {\"lon\": 8.4, \"lat\": 49.2");

		mvc.perform(post("/api/alternatives").contentType(MediaType.APPLICATION_JSON).content(request))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.alternatives", hasSize(greaterThan(0))))
			.andExpect(jsonPath("$.alternatives[0].waypoints[?(@.nights == 2)]", hasSize(1)))
			.andExpect(jsonPath("$.alternatives[0].days", hasSize(2)))
			.andExpect(jsonPath("$.alternatives[0].days[1].number").value(3));
	}

	@Test
	void explainsWhyThereIsNoSuggestion() throws Exception {
		doThrow(RoutingException.unavailable("BRouter ist nicht erreichbar.", null)).when(routing).route(any(), any(), any());

		mvc.perform(post("/api/suggestions").contentType(MediaType.APPLICATION_JSON)
				.content(SUGGESTION_REQUEST.formatted(40_000)))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.detail").value("BRouter ist nicht erreichbar."));
	}

	@Test
	void rejectsInvalidSuggestionRequest() throws Exception {
		mvc.perform(post("/api/suggestions").contentType(MediaType.APPLICATION_JSON)
			.content(SUGGESTION_REQUEST.formatted(1))).andExpect(status().isBadRequest());
	}

	@Test
	void escapesNames() throws Exception {
		mvc.perform(post("/api/tours").contentType(MediaType.APPLICATION_JSON)
			.content(TOUR.formatted("<script>alert(1)</script>", "A_TO_B")));
		mvc.perform(get("/touren")).andExpect(content().string(not(containsString("<script>alert"))));
	}

	private static MockMultipartFile gpx(String fileName, String time) {
		return new MockMultipartFile("files", fileName, "application/gpx+xml", GPX.formatted(time).getBytes());
	}
}
