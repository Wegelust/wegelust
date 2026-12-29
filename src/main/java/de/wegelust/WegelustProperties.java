package de.wegelust;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;

/**
 * @param baseUrl  the address in the browser, for links and passkeys
 * @param timeZone GPX files contain times in UTC, they are shown in this zone
 */
@ConfigurationProperties("wegelust")
public record WegelustProperties(URI baseUrl, ZoneId timeZone, Map map, Brouter brouter, Places places,
								Suggestions suggestions, Trips trips, Users users, Demo demo, Legal legal) {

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

	/** @param parallelism number of simultaneous requests, 0 to derive it from the number of CPU cores */
	public record Brouter(URI url, int parallelism) {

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
	 * @param timeBudget    round trips that are not calculated by then are not considered
	 * @param maxCandidates upper limit of calculated round trips, for computers that are faster than necessary
	 * @param supplyBudget  additional time to look for supplies along the best round trips
	 */
	public record Suggestions(Duration timeBudget, int maxCandidates, Duration supplyBudget) {
	}

	/**
	 * @param timeBudget how long trips of several days may be calculated
	 * @param poiBudget  how long to wait for lodgings, and for supplies
	 */
	public record Trips(Duration timeBudget, Duration poiBudget) {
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
	 * Who is responsible for this installation, shown to everybody. Empty values are shown as missing.
	 *
	 * @param city     with the postcode
	 * @param phone    optional
	 * @param reviewed whether the notes about what has to be checked are hidden
	 */
	public record Legal(String name, String street, String city, String email, String phone, boolean reviewed) {
	}

	/**
	 * @param storageLimit            for the imported files of each user
	 * @param requestsPerMinute       for each address, without scripts and the like
	 * @param signInRequestsPerMinute for each address, to pages that take a password or a link to create an account
	 */
	public record Users(DataSize storageLimit, int requestsPerMinute, int signInRequestsPerMinute) {
	}
}
