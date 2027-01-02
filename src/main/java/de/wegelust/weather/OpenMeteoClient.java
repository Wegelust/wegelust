package de.wegelust.weather;

import de.wegelust.WegelustProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/** The free access of Open-Meteo, which needs no key and is only allowed for non-commercial use. */
@Component
class OpenMeteoClient implements WeatherProvider {

	private static final Logger LOG = LoggerFactory.getLogger(OpenMeteoClient.class);

	private static final String VALUES = "precipitation,precipitation_probability,weather_code,wind_speed_10m,wind_direction_10m,wind_gusts_10m,uv_index";

	private final RestClient client;
	private final JsonMapper mapper;

	OpenMeteoClient(WegelustProperties properties, JsonMapper mapper) {
		HttpClient httpClient = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(2))
			.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(Duration.ofSeconds(5));
		this.client = RestClient.builder()
			.baseUrl(properties.weather().url().toString())
			.requestFactory(requestFactory)
			.build();
		this.mapper = mapper;
	}

	@Override
	public List<Forecast> load(List<WeatherCell> cells) {
		try {
			byte[] body = client.get().uri(uri -> uri.path("/v1/forecast")
				.queryParam("latitude", join(cells, WeatherCell::lat))
				.queryParam("longitude", join(cells, WeatherCell::lon))
				.queryParam("hourly", VALUES)
				.queryParam("forecast_days", Forecasts.DAYS)
				.queryParam("timezone", "UTC").queryParam("timeformat", "unixtime")
				.build()).retrieve().body(byte[].class);
			List<Forecast> forecasts = forecasts(mapper.readTree(body == null ? new byte[]{'[', ']'} : body));
			if (forecasts.size() != cells.size()) {
				throw new WeatherException("Number of forecasts does not match");
			}
			return forecasts;
		} catch (RestClientResponseException e) {
			// without its message, which may contain the places
			LOG.warn("Open-Meteo refuses a request with status {}", e.getStatusCode().value());
			throw new WeatherException(e, !e.getStatusCode().is4xxClientError() || e.getStatusCode().value() == 429);
		} catch (RestClientException | JacksonException | WeatherException e) {
			LOG.warn("Open-Meteo does not answer as expected: {}", e.getClass().getSimpleName());
			throw e instanceof WeatherException known ? known : new WeatherException(e, true);
		}
	}

	private static String join(List<WeatherCell> cells, ToDoubleFunction<WeatherCell> value) {
		return cells.stream().map(cell -> String.valueOf(value.applyAsDouble(cell))).collect(Collectors.joining(","));
	}

	/** A single place is not in a list. */
	private static List<Forecast> forecasts(JsonNode answer) {
		if (!answer.isArray()) {
			return List.of(forecast(answer));
		}
		List<Forecast> forecasts = new ArrayList<>();
		answer.forEach(place -> forecasts.add(forecast(place)));
		return forecasts;
	}

	private static Forecast forecast(JsonNode place) {
		JsonNode hourly = place.path("hourly");
		JsonNode times = hourly.path("time");
		if (times.isEmpty()) {
			throw new WeatherException("Forecast without hours");
		}
		int count = times.size();
		return new Forecast(Instant.ofEpochSecond(times.path(0).asLong(0)), Instant.now(), values(hourly, "precipitation", count),
			values(hourly, "precipitation_probability", count), values(hourly, "weather_code", count), values(hourly, "wind_speed_10m", count),
			values(hourly, "wind_direction_10m", count), values(hourly, "wind_gusts_10m", count), values(hourly, "uv_index", count));
	}

	private static double[] values(JsonNode hourly, String name, int count) {
		JsonNode list = hourly.path(name);
		double[] values = new double[count];
		for (int i = 0; i < count; i++) {
			JsonNode value = list.path(i);
			values[i] = value.isNumber() ? value.doubleValue() : Double.NaN;
		}
		return values;
	}
}
