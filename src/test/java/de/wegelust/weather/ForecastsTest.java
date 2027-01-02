package de.wegelust.weather;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.weather.Quota.Purpose;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Against a server that answers like Open-Meteo, never against the real one. */
@ExtendWith(OutputCaptureExtension.class)
class ForecastsTest {

	private static final WeatherCell HEIDELBERG = new WeatherCell(86, 494);
	private static final WeatherCell EBERBACH = new WeatherCell(89, 494);

	private final List<String> queries = new CopyOnWriteArrayList<>();
	private HttpServer server;
	private Instant now = Instant.parse("2027-06-12T10:00:00Z");

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void aSinglePlaceIsNotInAList() {
		answer();

		Map<WeatherCell, Forecast> found = forecasts(8_000).find(List.of(HEIDELBERG), false, Purpose.ROUTE);

		assertThat(found.get(HEIDELBERG).at(Instant.parse("2027-06-12T14:20:00Z"))).hasValueSatisfying(weather -> {
			// what has fallen until 15 o'clock, but the wind of 14 o'clock
			assertThat(weather.rain()).isEqualTo(1.5);
			assertThat(weather.gusts()).isEqualTo(45);
			assertThat(weather.wind()).isEqualTo(14);
			assertThat(weather.thunderstorm()).isFalse();
		});
	}

	@Test
	void onlyTellsTheCentersOfCellsInAnOrderThatDoesNotDependOnTheRide() {
		answer();

		Map<WeatherCell, Forecast> found = forecasts(8_000).find(List.of(EBERBACH, HEIDELBERG, EBERBACH), false, Purpose.ROUTE);

		assertThat(found).containsOnlyKeys(HEIDELBERG, EBERBACH);
		assertThat(queries).singleElement().asString()
			.contains("latitude=49.45,49.45&", "longitude=8.65,8.95&", "forecast_days=7", "timezone=UTC", "timeformat=unixtime");
	}

	@Test
	void cellsAreOnlyRequestedOnce() {
		answer();
		Forecasts forecasts = forecasts(8_000);

		forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE);
		forecasts.find(List.of(HEIDELBERG, EBERBACH), false, Purpose.AREA);

		assertThat(queries).hasSize(2);
		assertThat(queries.getLast()).contains("longitude=8.95&");
	}

	@Test
	void simultaneousRequestsLoadACellOnce() throws Exception {
		CountDownLatch arrived = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		server.createContext("/v1/forecast", exchange -> {
			queries.add(exchange.getRequestURI().getQuery());
			arrived.countDown();
			try {
				release.await(5, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			respond(exchange, 200, place());
		});
		Forecasts forecasts = forecasts(8_000);

		CompletableFuture<Map<WeatherCell, Forecast>> first = CompletableFuture.supplyAsync(() -> forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE));
		assertThat(arrived.await(5, TimeUnit.SECONDS)).isTrue();
		CompletableFuture<Map<WeatherCell, Forecast>> second = CompletableFuture.supplyAsync(() -> forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE));
		release.countDown();

		assertThat(first.get(5, TimeUnit.SECONDS)).hasSize(1);
		assertThat(second.get(5, TimeUnit.SECONDS)).hasSize(1);
		assertThat(queries).hasSize(1);
	}

	@Test
	void atMostAHundredCellsPerRequest() {
		answer();

		assertThat(forecasts(8_000).find(cells(0, 130), false, Purpose.ROUTE)).hasSize(130);

		assertThat(queries).extracting(query -> query.split("&")[0].split(",").length).containsExactly(100, 30);
	}

	@Test
	void pausesForAMinuteAfterTooManyRequests(CapturedOutput output) {
		fail(429);
		Forecasts forecasts = forecasts(8_000);

		assertThat(forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE)).isEmpty();
		now = now.plus(Duration.ofSeconds(59));
		assertThat(forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE)).isEmpty();
		assertThat(queries).hasSize(1);
		now = now.plus(Duration.ofSeconds(1));
		forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE);

		assertThat(queries).hasSize(2);
		assertThat(output).contains("status 429").doesNotContain("8.65").doesNotContain("49.45");
	}

	@Test
	void isMissingWhenTheRequestIsRefused(CapturedOutput output) {
		fail(400);

		assertThat(forecasts(8_000).find(List.of(HEIDELBERG), false, Purpose.ROUTE)).isEmpty();
		assertThat(output).contains("status 400").doesNotContain("8.65");
	}

	@Test
	void aRefusedRequestDoesNotPauseThoseOfOthers() {
		fail(400);
		Forecasts forecasts = forecasts(8_000);

		forecasts.find(List.of(HEIDELBERG), true, Purpose.ROUTE);
		forecasts.find(List.of(EBERBACH), false, Purpose.ROUTE);

		assertThat(queries).hasSize(2);
	}

	@Test
	void cellsAtTheEdgeOfTheMapAreNotRequested() {
		answer();

		assertThat(forecasts(8_000).find(List.of(WeatherCell.of(new Coordinate(180, 50, null)), WeatherCell.of(new Coordinate(8, 90, null)),
			new WeatherCell(-1801, 500), new WeatherCell(80, -901), HEIDELBERG), false, Purpose.ROUTE)).containsOnlyKeys(HEIDELBERG);
		assertThat(queries).singleElement().asString().startsWith("latitude=49.45&longitude=8.65&");
	}

	@Test
	void forecastsOfYesterdayAreTooShort() {
		answer();
		now = Instant.parse("2027-06-12T23:50:00Z");
		Forecasts forecasts = forecasts(8_000);

		forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE);
		now = now.plus(Duration.ofMinutes(9));
		forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE);
		assertThat(queries).hasSize(1);
		now = now.plus(Duration.ofMinutes(1));
		forecasts.find(List.of(HEIDELBERG), false, Purpose.ROUTE);

		assertThat(queries).hasSize(2);
	}

	@Test
	void nothingIsRequestedForAnAreaAfterTheForecast() {
		answer();
		AreaWeather area = new AreaWeather(forecasts(8_000));
		List<Coordinate> line = List.of(new Coordinate(8.65, 49.41, null), new Coordinate(8.98, 49.46, null));
		Instant late = now.plus(Duration.ofDays(8));

		assertThat(area.find(line, late, late.plus(Duration.ofHours(2)), now, false)).isEmpty();
		assertThat(queries).isEmpty();
		assertThat(area.find(line, now, now.plus(Duration.ofHours(2)), now, false)).isPresent();
	}

	@Test
	void theDemoAccountDoesNotUseUpTheMinute() {
		answer();
		Forecasts forecasts = forecasts(8_000);

		assertThat(forecasts.find(cells(0, 100), true, Purpose.ROUTE)).hasSize(100);
		assertThat(forecasts.find(cells(200, 1), true, Purpose.ROUTE)).isEmpty();
		assertThat(forecasts.find(cells(300, 100), false, Purpose.ROUTE)).hasSize(100);
		now = now.plus(Duration.ofMinutes(1));
		assertThat(forecasts.find(cells(200, 1), true, Purpose.ROUTE)).hasSize(1);
	}

	@Test
	void isMissingWhenThereIsNoAnswerInTime() {
		server.createContext("/v1/forecast", _ -> {
			try {
				Thread.sleep(8_000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});

		Instant start = Instant.now();
		assertThat(forecasts(8_000).find(List.of(HEIDELBERG), false, Purpose.ROUTE)).isEmpty();
		assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(7));
	}

	@Test
	void isMissingWhenTheAnswerDoesNotFit() {
		server.createContext("/v1/forecast", exchange -> respond(exchange, 200, place()));

		assertThat(forecasts(8_000).find(List.of(HEIDELBERG, EBERBACH), false, Purpose.ROUTE)).isEmpty();
	}

	@Test
	void stopsAtTheLimitOfTheDay() {
		answer();
		Forecasts forecasts = forecasts(100);

		assertThat(forecasts.find(cells(0, 60), false, Purpose.AREA)).hasSize(60);
		// the last quarter is left for routes
		assertThat(forecasts.find(cells(100, 20), false, Purpose.AREA)).isEmpty();
		assertThat(forecasts.find(cells(100, 20), false, Purpose.ROUTE)).hasSize(20);
		assertThat(forecasts.find(cells(200, 21), false, Purpose.ROUTE)).isEmpty();
		// what is already known can still be used
		assertThat(forecasts.find(cells(0, 60), false, Purpose.AREA)).hasSize(60);

		now = now.plus(Duration.ofDays(1));
		assertThat(forecasts.find(cells(200, 21), false, Purpose.ROUTE)).hasSize(21);
	}

	@Test
	void theDemoAccountGetsAnEighth() {
		answer();
		Forecasts forecasts = forecasts(80);

		assertThat(forecasts.find(cells(0, 10), true, Purpose.ROUTE)).hasSize(10);
		assertThat(forecasts.find(cells(50, 1), true, Purpose.ROUTE)).isEmpty();
		assertThat(forecasts.find(cells(50, 1), false, Purpose.ROUTE)).hasSize(1);
	}

	@Test
	void stopsAtTheLimitOfAMinute() {
		answer();
		Forecasts forecasts = forecasts(8_000);

		assertThat(forecasts.find(cells(0, 400), false, Purpose.ROUTE)).hasSize(400);
		assertThat(forecasts.find(cells(500, 1), false, Purpose.ROUTE)).isEmpty();
		now = now.plus(Duration.ofMinutes(1));
		assertThat(forecasts.find(cells(500, 1), false, Purpose.ROUTE)).hasSize(1);
	}

	@Test
	void requestsNothingWhenItIsDisabled() {
		answer();

		assertThat(forecasts(false, 8_000).find(List.of(HEIDELBERG), false, Purpose.ROUTE)).isEmpty();
		assertThat(queries).isEmpty();
	}

	private Forecasts forecasts(int dailyLimit) {
		return forecasts(true, dailyLimit);
	}

	private Forecasts forecasts(boolean enabled, int dailyLimit) {
		WegelustProperties properties = new WegelustProperties(null, null, null, null, null,
			new WegelustProperties.Weather(enabled, URI.create("http://localhost:" + server.getAddress().getPort()), dailyLimit),
			null, null, null, null, null, null, null, null);
		return new Forecasts(new OpenMeteoClient(properties, JsonMapper.shared()), properties, new SimpleMeterRegistry(), () -> now);
	}

	private static List<WeatherCell> cells(int from, int count) {
		return IntStream.range(from, from + count).mapToObj(x -> new WeatherCell(x, 490)).toList();
	}

	private void answer() {
		server.createContext("/v1/forecast", exchange -> {
			String query = URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
			queries.add(query);
			int count = query.split("&")[0].split(",").length;
			respond(exchange, 200, count == 1 ? place() : IntStream.range(0, count).mapToObj(_ -> place()).collect(Collectors.joining(",", "[", "]")));
		});
	}

	private void fail(int status) {
		server.createContext("/v1/forecast", exchange -> {
			queries.add(exchange.getRequestURI().getQuery());
			respond(exchange, status, "{\"error\": true, \"reason\": \"Something about 49.45, 8.65\"}");
		});
	}

	private static void respond(HttpExchange exchange, int status, String json) throws IOException {
		byte[] body = json.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
	}

	/** Each value tells its hour: a tenth of it as rain, the same as wind, and 30 more as gusts. */
	private static String place() {
		long start = Instant.parse("2027-06-12T00:00:00Z").getEpochSecond();
		return """
			{"latitude": 49.46, "longitude": 8.66, "hourly": {"time": [%s], "precipitation": [%s], "precipitation_probability": [%s],
			 "weather_code": [%s], "wind_speed_10m": [%s], "wind_direction_10m": [%s], "wind_gusts_10m": [%s], "uv_index": [%s]}}""".formatted(
			hours(hour -> String.valueOf(start + hour * 3600L)), hours(hour -> String.valueOf(hour / 10.0)), hours(_ -> "null"), hours(_ -> "61"),
			hours(String::valueOf), hours(_ -> "270"), hours(hour -> String.valueOf(hour + 30)), hours(_ -> "3.5"));
	}

	private static String hours(IntFunction<String> value) {
		return IntStream.range(0, 168).mapToObj(value).collect(Collectors.joining(","));
	}
}
