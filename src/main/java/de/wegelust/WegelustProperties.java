package de.wegelust;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

/**
 * @param baseUrl  the address in the browser, for links and passkeys
 * @param timeZone GPX files contain times in UTC, they are shown in this zone
 */
@ConfigurationProperties("wegelust")
public record WegelustProperties(URI baseUrl, ZoneId timeZone, Map map, Brouter brouter, Geocoding geocoding, Weather weather, Places places,
								Suggestions suggestions, Trips trips, Users users, Garmin garmin, Demo demo, Legal legal, @DefaultValue Support support) {

	/**
	 * The URLs of raster tiles contain the placeholders {z}, {x} and {y}, so they are no valid URIs.
	 *
	 * @param satelliteEnabled whether the satellite image can be chosen without an API key
	 * @param satelliteKeyUrl  used as soon as an admin has entered a key
	 * @param satelliteCheckUrl tells whether the key is valid
	 */
	public record Map(URI styleUrl, boolean satelliteEnabled, String satelliteUrl, String satelliteKeyUrl, String satelliteCheckUrl,
					  boolean cycleRoutesEnabled, String cycleRoutesUrl, String terrainUrl,
					  double longitude, double latitude, double zoom) {
	}

	/**
	 * @param segmentsDirectory where BRouter reads its data, only to tell how old it is
	 * @param parallelism       number of simultaneous requests, 0 to derive it from the number of CPU cores
	 */
	public record Brouter(URI url, Path segmentsDirectory, int parallelism) {

		/** BRouter is started with one thread more, and terminates older requests if there are too many. */
		private static final int MAX_PARALLELISM = 4;

		public int effectiveParallelism() {
			int wanted = parallelism > 0 ? parallelism : Runtime.getRuntime().availableProcessors();
			return Math.clamp(wanted, 1, MAX_PARALLELISM);
		}

		/** One less, so that planning does not have to wait for a search. */
		public int searchParallelism() {
			return Math.max(1, effectiveParallelism() - 1);
		}
	}

	/**
	 * @param url       of Photon, which finds places by their name
	 * @param directory where its data is, only to tell for which regions that is
	 */
	public record Geocoding(URI url, Path directory) {
	}

	/**
	 * @param enabled    otherwise nobody gets any weather, and nothing is ever requested
	 * @param url        of Open-Meteo, or of an own server with its software
	 * @param dailyLimit how many cells of the grid may be requested per day, some of them are kept for the routes themselves
	 */
	public record Weather(boolean enabled, URI url, int dailyLimit) {
	}

	/**
	 * @param geofabrikUrl   where the extracts of OpenStreetMap come from
	 * @param defaultRegions ids at Geofabrik, imported at the first start
	 * @param directory      for the files of a running import
	 * @param reserve        has to be left on the disk after downloading an extract
	 * @param retryDelay     before a download that was interrupted is continued
	 * @param stallTimeout   when a download that does not receive anything counts as interrupted
	 * @param updateCron     when the data of all regions is updated, "-" for never
	 * @param osmium         the command to run osmium in the directory
	 * @param osmiumCleanup  the command to end an osmium that is still running, empty if that is not necessary
	 */
	public record Places(URI geofabrikUrl, List<String> defaultRegions, Path directory, DataSize reserve, Duration retryDelay,
						 Duration stallTimeout, String updateCron, List<String> osmium, List<String> osmiumCleanup) {
	}

	/**
	 * @param timeBudget    for round trips of up to 100 km, longer ones get more in proportion to their length
	 * @param maxTimeBudget the search continues until then if there is no round trip yet that matches the criteria
	 * @param maxCandidates upper limit of calculated round trips, for computers that are faster than necessary
	 * @param supplyBudget  additional time to look for supplies along the best round trips
	 */
	public record Suggestions(Duration timeBudget, Duration maxTimeBudget, int maxCandidates, Duration supplyBudget) {

		private static final double METERS_OF_TIME_BUDGET = 100_000;
		private static final double METERS_OF_FULL_SECTION_BUDGET = 60_000;

		/** For a part of a route with this length, or all of it. Nobody waits long for a short one, and there is less to find. */
		public Duration timeBudgetForSection(double distanceMeters) {
			if (distanceMeters >= METERS_OF_FULL_SECTION_BUDGET) {
				return timeBudgetFor(distanceMeters);
			}
			return Duration.ofMillis((long) (timeBudget.toMillis() * Math.max(distanceMeters / METERS_OF_FULL_SECTION_BUDGET, 0.3)));
		}

		/** Routes take longer to calculate the longer they are. */
		public Duration timeBudgetFor(double distanceMeters) {
			Duration wanted = Duration.ofMillis((long) (timeBudget.toMillis() * Math.max(1, distanceMeters / METERS_OF_TIME_BUDGET)));
			return wanted.compareTo(maxTimeBudget) < 0 ? wanted : maxTimeBudget;
		}
	}

	/**
	 * @param timeBudget how long trips of several days may be calculated
	 * @param poiBudget  how long to wait for lodgings, and for supplies
	 */
	public record Trips(Duration timeBudget, Duration poiBudget) {
	}

	/**
	 * @param url           of the Personal API
	 * @param encryptionKey for the API keys of the users. Empty if nobody can enter one.
	 */
	public record Garmin(URI url, String encryptionKey) {

		/** The key must not get into a log. */
		@Override
		public String toString() {
			return "Garmin[url=" + url + "]";
		}
	}

	/**
	 * The account for everybody who wants to try Wegelust.
	 *
	 * @param password  empty if there is no such account
	 * @param resetCron when everything that others have stored there is deleted
	 */
	public record Demo(String username, String password, String resetCron) {
	}

	/**
	 * Who is responsible for this server, shown to everybody. Lines that are empty are left out.
	 *
	 * @param city with the postcode
	 */
	public record Legal(String name, String street, String city, String email) {
	}

	/**
	 * Where visitors can give money for running this server.
	 *
	 * @param url null if nobody is asked for it
	 */
	public record Support(@Nullable URI url) {

		public Support {
			if (url != null && url.toString().isBlank()) {
				url = null;
			}
			// without it, browsers would look for the page on this server
			if (url != null && (url.getHost() == null || !List.of("https", "http").contains(url.getScheme()))) {
				throw new IllegalArgumentException("wegelust.support.url has to be a complete address like https://example.org/support, but is " + url);
			}
		}

		public boolean isAvailable() {
			return url != null;
		}

		/** To tell visitors where the link leads to. */
		public String site() {
			return isKofi() ? "Ko-fi" : host();
		}

		/** Many know its logo, so it is shown on the link. */
		public boolean isKofi() {
			return host().equals("ko-fi.com");
		}

		private String host() {
			return url == null ? "" : url.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
		}
	}

	/**
	 * @param storageLimit            for the imported files of each user
	 * @param requestsPerMinute       for each address, without scripts and the like
	 * @param signInRequestsPerMinute for each address, to pages that take a password or a link to create an account
	 */
	public record Users(DataSize storageLimit, int requestsPerMinute, int signInRequestsPerMinute) {
	}
}
