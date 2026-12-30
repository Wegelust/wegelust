package de.wegelust.garmin;

import de.wegelust.WegelustProperties;
import de.wegelust.garmin.GarminException.Reason;
import de.wegelust.routing.Bike;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/**
 * Garmin's Personal API. The requests are those of <a href="https://github.com/garmin/connect-personal-api-python">its own
 * client</a>, see docs/RIDE-SYNC.md.
 */
@Component
class GarminClient {

	private static final int PAGE_SIZE = 100;
	/** More rides than anybody has. */
	private static final int MAX_PAGES = 200;
	private static final int MAX_REDIRECTS = 3;
	/** The limits are not known, so there is a short break between two requests. */
	private static final Duration PAUSE = Duration.ofMillis(200);
	/** Without the second type Garmin answers with 406. */
	private static final String ZIP = "application/zip, application/x-zip-compressed, application/octet-stream";

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private final URI url;
	private final JsonMapper mapper;

	GarminClient(WegelustProperties properties, JsonMapper mapper) {
		this.url = properties.garmin().url();
		this.mapper = mapper;
	}

	/** Exchanges the API key for a token, which is valid for 24 hours. */
	String token(String apiKey) {
		HttpRequest.Builder request = HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.noBody());
		byte[] token = send(request, url.resolve("/personalapitoken-service/personal-api/personal-api-key/token"), "ApiKey " + apiKey, "*/*");
		return new String(token, StandardCharsets.UTF_8).strip();
	}

	/** All rides without their files, the newest first. */
	List<GarminRide> rides(String token) {
		Map<Long, GarminRide> rides = new LinkedHashMap<>();
		int offset = 0;
		for (int page = 0; page < MAX_PAGES; page++) {
			List<GarminRide> next = ridesFrom(token, offset);
			int known = rides.size();
			next.forEach(ride -> rides.put(ride.id(), ride));
			// a page may be smaller than requested, so only one without anything new is the last
			if (rides.size() == known) {
				break;
			}
			offset += next.size();
			pause();
		}
		return List.copyOf(rides.values());
	}

	private List<GarminRide> ridesFrom(String token, int offset) {
		byte[] content = get(token, "/activitylist-service/activities/search/activities?activityType=cycling&start=" + offset
			+ "&limit=" + PAGE_SIZE, "application/json");
		if (content.length == 0) {
			return List.of();
		}
		try {
			JsonNode activities = mapper.readTree(content);
			if (!activities.isArray()) {
				throw unexpected();
			}
			List<GarminRide> rides = new ArrayList<>();
			for (JsonNode activity : activities) {
				long id = activity.path("activityId").asLong(0);
				if (id <= 0) {
					throw unexpected();
				}
				rides.add(new GarminRide(id, activity.path("activityName").asString(null), bike(activity.path("activityType").path("typeKey").asString("")),
					activity.path("startLatitude").isNumber()));
			}
			return rides;
		} catch (JacksonException e) {
			throw unexpected();
		}
	}

	private static Bike bike(String type) {
		if (type.contains("gravel")) {
			return Bike.GRAVEL;
		}
		return type.contains("mountain") || type.contains("downhill") || type.contains("mtb") ? Bike.MTB : Bike.ROAD;
	}

	/** The original file of the device in a ZIP file. */
	byte[] download(String token, long id) {
		pause();
		return get(token, "/download-service/files/activity/" + id, ZIP);
	}

	private byte[] get(String token, String path, String accept) {
		return send(HttpRequest.newBuilder().GET(), url.resolve(path), "Bearer " + token, accept);
	}

	private byte[] send(HttpRequest.Builder request, URI address, String authorization, String accept) {
		request.timeout(Duration.ofSeconds(60)).header("Accept", accept);
		URI current = address;
		try {
			for (int i = 0; i <= MAX_REDIRECTS; i++) {
				HttpRequest.Builder next = request.copy().uri(current);
				// a redirect must not get the key or the token to another server
				if (current.getScheme().equals(url.getScheme()) && current.getAuthority().equals(url.getAuthority())) {
					next.header("Authorization", authorization);
				}
				HttpResponse<byte[]> response = client.send(next.build(), HttpResponse.BodyHandlers.ofByteArray());
				int status = response.statusCode();
				if (status >= 200 && status < 300) {
					return response.body();
				}
				if (status == 401 || status == 403) {
					throw new GarminException("Garmin nimmt den API-Key nicht an. Vielleicht ist er abgelaufen.", Reason.KEY_REJECTED);
				}
				if (status == 429) {
					throw new GarminException("Garmin nimmt gerade keine weiteren Anfragen an. Versuche es später noch einmal.", Reason.LIMITED);
				}
				String location = response.headers().firstValue("Location").orElse(null);
				if (status < 300 || status >= 400 || location == null) {
					throw new GarminException("Garmin antwortet mit einem Fehler (" + status + "). Versuche es später noch einmal.", Reason.FAILED);
				}
				current = current.resolve(location);
			}
			throw unexpected();
		} catch (IOException | IllegalArgumentException e) {
			throw new GarminException("Garmin ist nicht erreichbar. Versuche es später noch einmal.", Reason.UNAVAILABLE);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new CancellationException("Interrupted");
		}
	}

	private static GarminException unexpected() {
		return new GarminException("Garmin antwortet anders als erwartet.", Reason.FAILED);
	}

	private static void pause() {
		try {
			Thread.sleep(PAUSE);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new CancellationException("Interrupted");
		}
	}
}
