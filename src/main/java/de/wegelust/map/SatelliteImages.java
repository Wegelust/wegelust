package de.wegelust.map;

import de.wegelust.WegelustProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Pattern;

/** Satellite images of Esri. They need an API key, which an admin enters. Without one they are switched off. */
@Service
public class SatelliteImages {

	/** Before a key expires. */
	private static final int WARNING_DAYS = 30;
	/** Esri does not offer more. */
	private static final int MAX_VALID_DAYS = 366;
	private static final Pattern KEY = Pattern.compile("[\\w.-]{20,1000}");

	private static final String UNREACHABLE = "Esri ist nicht erreichbar. Versuche es später noch einmal.";

	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private final JdbcClient jdbc;
	private final WegelustProperties properties;
	private final Clock clock;

	SatelliteImages(JdbcClient jdbc, WegelustProperties properties) {
		this.jdbc = jdbc;
		this.properties = properties;
		this.clock = Clock.system(properties.timeZone());
	}

	public Optional<MapKey> key() {
		return jdbc.sql("select api_key, expires_on from map_key").query(MapKey.class).optional();
	}

	/** The address of the tiles for the browser, empty if there are none. */
	public Optional<String> url() {
		WegelustProperties.Map map = properties.map();
		return key().filter(key -> !isExpired(key)).map(key -> urlWith(key.apiKey()))
			.or(() -> map.satelliteEnabled() ? Optional.of(map.satelliteUrl()) : Optional.empty());
	}

	private String urlWith(String apiKey) {
		return properties.map().satelliteKeyUrl() + "?token=" + apiKey;
	}

	private boolean isExpired(MapKey key) {
		return key.expiresOn().isBefore(LocalDate.now(clock));
	}

	/** What the admin should do about the key, empty if everything is fine. */
	public Optional<String> warning() {
		return key().filter(key -> key.expiresOn().isBefore(LocalDate.now(clock).plusDays(WARNING_DAYS)))
			.map(key -> isExpired(key) ? "Der API-Key für Satellitenbilder ist abgelaufen."
				: "Der API-Key für Satellitenbilder läuft bald ab.");
	}

	/** Stores the key if Esri accepts it. */
	public void setKey(String apiKey, LocalDate expiresOn) {
		String key = apiKey.strip();
		LocalDate today = LocalDate.now(clock);
		if (!KEY.matcher(key).matches()) {
			throw new MapKeyException("Das sieht nicht nach einem API-Key von Esri aus.");
		}
		if (expiresOn.isBefore(today) || expiresOn.isAfter(today.plusDays(MAX_VALID_DAYS))) {
			throw new MapKeyException("Das Ablaufdatum muss innerhalb des nächsten Jahres liegen.");
		}
		check(key);
		jdbc.sql("""
				insert into map_key (api_key, expires_on) values (:key, :expiresOn)
				on conflict (id) do update set api_key = :key, expires_on = :expiresOn, created_at = now()""")
			.param("key", key).param("expiresOn", expiresOn).update();
	}

	public void removeKey() {
		jdbc.sql("delete from map_key").update();
	}

	/**
	 * Uses the key like a browser. The tiles alone are not enough, because Esri also delivers them for a wrong key as long as
	 * it looks like one. The other service checks it, and needs the same privilege.
	 */
	private void check(String key) {
		if (answer(properties.map().satelliteCheckUrl() + "?token=" + key).isEmpty()
			|| answer(urlWith(key).replaceAll("\\{[xyz]}", "0")).filter(type -> type.startsWith("image/")).isEmpty()) {
			throw new MapKeyException("Esri nimmt diesen Key nicht an. Prüfe, ob er für Basiskarten gilt und für diese Adresse: "
				+ properties.baseUrl());
		}
	}

	/** The type of the content, or empty if the request is rejected. */
	private Optional<String> answer(String url) {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
			.timeout(Duration.ofSeconds(15))
			// the key may be limited to this address
			.header("Referer", properties.baseUrl().toString().replaceFirst("/?$", "/"))
			.build();
		try {
			HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
			if (response.statusCode() >= 500) {
				throw new MapKeyException(UNREACHABLE);
			}
			return response.statusCode() == 200 ? response.headers().firstValue("Content-Type") : Optional.empty();
		} catch (IOException e) {
			throw new MapKeyException(UNREACHABLE);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MapKeyException("Die Prüfung wurde unterbrochen.");
		}
	}
}
