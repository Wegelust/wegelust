package de.wegelust.web;

import com.sun.net.httpserver.HttpServer;
import de.wegelust.TestcontainersConfiguration;
import de.wegelust.user.Role;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** With a server that answers like Open-Meteo: it always rains a lot. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RideAdviceWebTest {

	private static final List<String> QUERIES = new CopyOnWriteArrayList<>();
	private static final HttpServer SERVER = start();

	/** Tomorrow, so that there is a forecast. */
	private static final LocalDate DAY = LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(1);

	/** About 22 km to the north. */
	private static final String RIDE = """
		{"coordinates": [[8.4123, 49.0123, 100], [8.4123, 49.1123, 100], [8.4123, 49.2123, 100]], "departure": %s, "speed": %s, "days": []}""";

	private static final String ADVICE = """
		{"ride": %s, "stops": [{"meters": 0, "place": null}, {"meters": 20000, "place":
		 {"id": "node/1", "type": "BAKERY", "name": "Dorfbäcker", "openingHours": "Mo-Su,PH 07:00-10:30", "website": null,
		  "bikeFriendly": false, "tents": false, "lon": 8.4123, "lat": 49.19}}], "places": []}""";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;

	private SignedInUser anna;

	@DynamicPropertySource
	static void weather(DynamicPropertyRegistry registry) {
		registry.add("wegelust.weather.url", () -> "http://localhost:" + SERVER.getAddress().getPort());
	}

	@AfterAll
	static void stop() {
		SERVER.stop(0);
	}

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user restart identity cascade").update();
		anna = new SignedInUser(users.insert("anna", "-", Role.USER), "anna", Role.USER, false, null);
		QUERIES.clear();
	}

	private static String ride(String departure, String speed) {
		return RIDE.formatted(departure, speed);
	}

	private static String tomorrow() {
		return ride("\"" + DAY + "T10:00\"", "20");
	}

	private ResultActions send(String path, String json) throws Exception {
		return mvc.perform(post(path).with(user(anna)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private void setWeather(boolean wanted) throws Exception {
		mvc.perform(put("/api/settings/weather").with(user(anna)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"enabled\": %s}".formatted(wanted))).andExpect(status().is2xxSuccessful());
	}

	@Test
	void tellsWhenSomebodyArrivesAndWhatMatters() throws Exception {
		send("/api/ride-advice", ADVICE.formatted(tomorrow())).andExpect(status().isOk())
			.andExpect(jsonPath("$.departure").value(DAY + "T10:00:00"))
			.andExpect(jsonPath("$.suggested").value(false))
			.andExpect(jsonPath("$.arrivals", hasSize(2)))
			.andExpect(jsonPath("$.arrivals[1].time").value(DAY + "T11:00:00"))
			.andExpect(jsonPath("$.places[0].state").value("CLOSED"))
			.andExpect(jsonPath("$.hints[*].kind", hasItem("RAIN")))
			.andExpect(jsonPath("$.hints[*].kind", hasItem("CLOSED")))
			.andExpect(jsonPath("$.weather").value("KNOWN"))
			.andExpect(jsonPath("$.course[0].weather.rain").value(5.0))
			.andExpect(jsonPath("$.wind", hasSize(1)))
			.andExpect(jsonPath("$.wind[0].gusts").value(25.0))
			.andExpect(jsonPath("$.levels.jacket").value(1.0));
	}

	@Test
	void onlyDaysWithAForecastCanBeChosen() throws Exception {
		send("/api/ride-advice", ADVICE.formatted(tomorrow())).andExpect(jsonPath("$.departureDays.first").exists())
			.andExpect(jsonPath("$.departureDays.last").exists());
		mvc.perform(get("/").with(user(anna))).andExpect(content().string(matchesPattern("(?s).*id=\"departure-date\" type=\"date\" min=\"[-0-9]{10}\" max=\"[-0-9]{10}\".*")));

		setWeather(false);

		send("/api/ride-advice", ADVICE.formatted(tomorrow())).andExpect(jsonPath("$.departureDays.last").isEmpty());
		mvc.perform(get("/").with(user(anna))).andExpect(content().string(matchesPattern("(?s).*id=\"departure-date\" type=\"date\" min=\"[-0-9]{10}\" required.*")));
	}

	@Test
	void onlyCoarsePlacesLeaveTheServer() throws Exception {
		// far from the others, because forecasts are kept
		send("/api/ride-advice", ADVICE.formatted(tomorrow().replace("49.", "52."))).andExpect(status().isOk());

		assertThat(QUERIES).singleElement().asString().startsWith("latitude=52.")
			.doesNotContain("52.0123", "8.4123", "anna", DAY.toString(), "T10:00");
	}

	@Test
	void withoutTheWeatherNothingIsRequested() throws Exception {
		setWeather(false);

		send("/api/ride-advice", ADVICE.formatted(tomorrow().replace("49.", "51."))).andExpect(status().isOk())
			.andExpect(jsonPath("$.weather").value("OFF"))
			.andExpect(jsonPath("$.arrivals", hasSize(2)))
			.andExpect(jsonPath("$.hints[*].kind", hasItem("CLOSED")));
		send("/api/weather-area", tomorrow().replace("49.", "51.")).andExpect(status().isOk()).andExpect(jsonPath("$.grid").isEmpty());
		assertThat(QUERIES).isEmpty();
		mvc.perform(get("/").with(user(anna))).andExpect(content().string(containsString("data-weather=\"false\"")));

		setWeather(true);
		mvc.perform(get("/").with(user(anna))).andExpect(content().string(containsString("data-weather=\"true\"")));
	}

	@Test
	void theAreaIsLargerThanTheRoute() throws Exception {
		send("/api/weather-area", tomorrow()).andExpect(status().isOk())
			.andExpect(jsonPath("$.grid.west").value(lessThan(8.0)))
			.andExpect(jsonPath("$.grid.south").value(lessThan(48.9)))
			.andExpect(jsonPath("$.grid.columns").value(greaterThan(10)))
			.andExpect(jsonPath("$.grid.rain[0][0]").value(5.0))
			.andExpect(jsonPath("$.levels.jacket").value(1.0));
	}

	@Test
	void suggestsADepartureInsteadOfThePast() throws Exception {
		send("/api/ride-advice", ADVICE.formatted(ride("\"2020-05-01T10:00\"", "20"))).andExpect(status().isOk())
			.andExpect(jsonPath("$.suggested").value(true))
			.andExpect(jsonPath("$.departure").value(not(containsString("2020"))));
		send("/api/ride-advice", ADVICE.formatted(ride("null", "20"))).andExpect(status().isOk());
	}

	@ParameterizedTest
	@CsvSource({"4, 2027-06-01T10:00", "61, 2027-06-01T10:00", "20, 2999-06-01T10:00", "20, tomorrow"})
	void refusesWhatIsNotPossible(String speed, String departure) throws Exception {
		send("/api/ride-advice", ADVICE.formatted(ride("\"" + departure + "\"", speed))).andExpect(status().isBadRequest());
		send("/api/weather-area", ride("\"" + departure + "\"", speed)).andExpect(status().isBadRequest());
	}

	@Test
	void refusesListsWithoutContent() throws Exception {
		String ride = tomorrow();
		send("/api/ride-advice", "{\"ride\": %s, \"stops\": [null], \"places\": []}".formatted(ride)).andExpect(status().isBadRequest());
		send("/api/ride-advice", "{\"ride\": %s, \"stops\": [], \"places\": [null]}".formatted(ride)).andExpect(status().isBadRequest());
		send("/api/weather-area", ride.replace("\"days\": []", "\"days\": [null]")).andExpect(status().isBadRequest());
	}

	private static HttpServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/v1/forecast", exchange -> {
				String query = URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
				QUERIES.add(query);
				int count = query.split("&")[0].split(",").length;
				String json = IntStream.range(0, count).mapToObj(_ -> place()).collect(Collectors.joining(",", count == 1 ? "" : "[", count == 1 ? "" : "]"));
				byte[] body = json.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			return server;
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String place() {
		long today = Instant.now().truncatedTo(ChronoUnit.DAYS).getEpochSecond();
		return """
			{"hourly": {"time": [%s], "precipitation": [%s], "precipitation_probability": [%s], "weather_code": [%s],
			 "wind_speed_10m": [%s], "wind_direction_10m": [%s], "wind_gusts_10m": [%s], "uv_index": [%s]}}""".formatted(
			hours(hour -> String.valueOf(today + hour * 3600L)), hours(_ -> "5"), hours(_ -> "90"), hours(_ -> "61"), hours(_ -> "15"),
			hours(_ -> "180"), hours(_ -> "25"), hours(_ -> "1"));
	}

	private static String hours(IntFunction<String> value) {
		return IntStream.range(0, 168).mapToObj(value).collect(Collectors.joining(","));
	}
}
