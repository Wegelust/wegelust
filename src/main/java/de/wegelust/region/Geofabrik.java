package de.wegelust.region;

import de.wegelust.WegelustProperties;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/** Downloads extracts of OpenStreetMap from Geofabrik. Only what is in their directory can be downloaded. */
@Component
class Geofabrik {

	private static final Logger LOG = LoggerFactory.getLogger(Geofabrik.class);

	private static final Duration DIRECTORY_AGE = Duration.ofDays(1);
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
	private static final int ATTEMPTS = 5;

	private final HttpClient client = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(10))
		.followRedirects(HttpClient.Redirect.NORMAL)
		.build();
	private final String baseUrl;
	private final Duration retryDelay;
	private final Duration stallTimeout;
	private final JsonMapper mapper;
	private List<Extract> directory = List.of();
	private Instant loadedAt = Instant.MIN;

	Geofabrik(WegelustProperties properties, JsonMapper mapper) {
		this.baseUrl = properties.places().geofabrikUrl().toString().replaceFirst("/$", "");
		this.retryDelay = properties.places().retryDelay();
		this.stallTimeout = properties.places().stallTimeout();
		this.mapper = mapper;
	}

	/** All extracts, sorted by their path. */
	synchronized List<Extract> extracts() {
		if (loadedAt.isBefore(Instant.now().minus(DIRECTORY_AGE))) {
			try {
				directory = parse(text(baseUrl + "/index-v1-nogeom.json"));
				loadedAt = Instant.now();
			} catch (IOException | JacksonException e) {
				LOG.warn("Could not load the directory of Geofabrik", e);
				if (directory.isEmpty()) {
					throw new RegionException("Das Verzeichnis von Geofabrik ist nicht erreichbar.", e);
				}
			}
		}
		return directory;
	}

	Optional<Extract> find(String id) {
		return extracts().stream().filter(extract -> extract.id().equals(id)).findFirst();
	}

	private List<Extract> parse(String json) {
		Map<String, JsonNode> regions = new HashMap<>();
		for (JsonNode feature : mapper.readTree(json).path("features")) {
			JsonNode region = feature.path("properties");
			regions.put(region.path("id").asString(""), region);
		}
		return regions.values().stream()
			.filter(region -> url(region, "pbf") != null && url(region, "poly") != null)
			.map(region -> new Extract(region.path("id").asString(), path(region, regions), url(region, "pbf"), url(region, "poly")))
			.sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
			.toList();
	}

	/** The names of the region and of those it is part of, the largest first. */
	private static String path(JsonNode region, Map<String, JsonNode> regions) {
		String name = region.path("name").asString("").replaceAll("<[^>]*>", " ").strip();
		JsonNode parent = regions.get(region.path("parent").asString(""));
		return parent == null ? name : path(parent, regions) + " › " + name;
	}

	/** Null if there is none, or if it leads to another server. */
	private @Nullable String url(JsonNode region, String kind) {
		String url = region.path("urls").path(kind).asString("");
		return url.startsWith(baseUrl + "/") && !url.contains("..") ? url : null;
	}

	long size(Extract extract) throws IOException {
		HttpResponse<Void> response = send(request(extract.pbf()).timeout(REQUEST_TIMEOUT).method("HEAD", HttpRequest.BodyPublishers.noBody()),
			BodyHandlers.discarding());
		return response.headers().firstValueAsLong("Content-Length").orElseThrow(() -> new IOException("Size is unknown"));
	}

	String outline(Extract extract) throws IOException {
		return text(extract.poly());
	}

	/**
	 * Continues after interruptions, also if the server just does not send any more, and compares the checksum at the end.
	 *
	 * @param progress  receives the part that has been downloaded, from 0 to 1
	 * @param cancelled ends the download early
	 */
	void download(Extract extract, long size, Path target, DoubleConsumer progress, BooleanSupplier cancelled) throws IOException {
		String expected = text(extract.pbf() + ".md5").split("\\s", 2)[0];
		MessageDigest digest = md5();
		long done = 0;
		int failures = 0;
		try (OutputStream output = Files.newOutputStream(target)) {
			while (done < size && !cancelled.getAsBoolean()) {
				try {
					HttpRequest.Builder request = request(extract.pbf()).timeout(REQUEST_TIMEOUT);
					if (done > 0) {
						request.header("Range", "bytes=" + done + "-");
					}
					HttpResponse<InputStream> response = send(request, BodyHandlers.ofInputStream());
					try (InputStream input = response.body(); Watchdog watchdog = new Watchdog(input, stallTimeout, cancelled)) {
						if (done > 0 && response.statusCode() != 206) {
							throw new IOException("The download can not be continued");
						}
						byte[] buffer = new byte[1 << 16];
						int read;
						while (!cancelled.getAsBoolean() && (read = input.read(buffer)) >= 0) {
							watchdog.received();
							output.write(buffer, 0, read);
							digest.update(buffer, 0, read);
							done += read;
							progress.accept((double) done / size);
							if (done > size) {
								throw new RegionException("Der Auszug hat sich während des Ladens geändert.", null);
							}
						}
					}
				} catch (IOException e) {
					if (cancelled.getAsBoolean()) {
						return;
					}
					// a full disk does not get better by trying again
					if (++failures >= ATTEMPTS || Files.getFileStore(target).getUsableSpace() < (1 << 20)) {
						throw e;
					}
					LOG.info("The download of {} was interrupted, it will be continued: {}", extract.id(), e.toString());
					sleep();
				}
			}
		}
		if (!cancelled.getAsBoolean() && !HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(expected)) {
			throw new RegionException("Die Prüfsumme des Auszugs stimmt nicht. Vielleicht wurde er gerade aktualisiert.", null);
		}
	}

	private void sleep() throws IOException {
		try {
			Thread.sleep(retryDelay);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted", e);
		}
	}

	private String text(String url) throws IOException {
		return send(request(url).timeout(REQUEST_TIMEOUT), BodyHandlers.ofString()).body();
	}

	private static HttpRequest.Builder request(String url) {
		return HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "bike-route-planner/1.0");
	}

	private <T> HttpResponse<T> send(HttpRequest.Builder request, HttpResponse.BodyHandler<T> handler) throws IOException {
		try {
			HttpResponse<T> response = client.send(request.build(), handler);
			if (response.statusCode() / 100 != 2) {
				if (response.body() instanceof InputStream body) {
					body.close();
				}
				throw new IOException("Status " + response.statusCode() + " for " + response.uri());
			}
			return response;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted", e);
		}
	}

	private static MessageDigest md5() {
		try {
			return MessageDigest.getInstance("MD5");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Closes a download that has been cancelled or does not receive anything, because reading would wait for ever. */
	private static final class Watchdog implements AutoCloseable {

		private final Thread thread;
		private volatile long receivedAt = System.nanoTime();

		private Watchdog(InputStream input, Duration stallTimeout, BooleanSupplier cancelled) {
			this.thread = Thread.ofVirtual().name("download-watchdog").start(() -> {
				try {
					while (!cancelled.getAsBoolean() && System.nanoTime() - receivedAt < stallTimeout.toNanos()) {
						Thread.sleep(200);
					}
					input.close();
				} catch (InterruptedException | IOException e) {
					// the download is complete, or already broken
				}
			});
		}

		private void received() {
			receivedAt = System.nanoTime();
		}

		@Override
		public void close() {
			thread.interrupt();
		}
	}

	/** @param name with those of the regions it is part of */
	record Extract(String id, String name, String pbf, String poly) {
	}
}
