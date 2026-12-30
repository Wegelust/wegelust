package de.wegelust.garmin;

import de.wegelust.WegelustProperties;
import de.wegelust.garmin.GarminException.Reason;
import de.wegelust.importing.ImportService;
import de.wegelust.importing.ImportService.Stored;
import de.wegelust.recording.RecordingSources;
import de.wegelust.recording.RecordingSources.Source;
import de.wegelust.storage.StorageFullException;
import de.wegelust.track.UnreadableFileException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Fetches the rides of a user from Garmin Connect, when the user asks for it. */
@Service
public class GarminService {

	private static final Logger LOG = LoggerFactory.getLogger(GarminService.class);
	/** Its format is not documented. These characters are safe in a header. */
	private static final Pattern KEY = Pattern.compile("[\\x21-\\x7E]{8,2000}");

	/** So many downloads in a row that fail are not the fault of single rides. */
	private static final int MAX_FAILURES = 3;
	private static final int WARNING_DAYS = 21;
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy 'um' HH:mm", Locale.GERMAN);

	private final GarminClient client;
	private final GarminRepository repository;
	private final RecordingSources sources;
	private final ImportService importService;
	private final Clock clock;
	private final @Nullable SecretBox secrets;
	/** The last fetch of each user, also after it has ended. */
	private final Map<Long, GarminFetch> fetches = new ConcurrentHashMap<>();

	GarminService(GarminClient client, GarminRepository repository, RecordingSources sources, ImportService importService,
				  WegelustProperties properties) {
		this.client = client;
		this.repository = repository;
		this.sources = sources;
		this.importService = importService;
		this.clock = Clock.system(properties.timeZone());
		String key = properties.garmin().encryptionKey();
		this.secrets = key.isBlank() ? null : new SecretBox(key);
	}

	/** API keys are only accepted if they can be stored safely. */
	public boolean isAvailable() {
		return secrets != null;
	}

	public Optional<GarminAccount> account(long userId) {
		return isAvailable() ? repository.findAccount(userId) : Optional.empty();
	}

	/** Stores the key if Garmin accepts it. */
	public void setKey(long userId, String apiKey, @Nullable LocalDate expiresOn) {
		String key = apiKey.strip();
		if (!KEY.matcher(key).matches()) {
			throw new GarminException("Das sieht nicht nach einem API-Key von Garmin aus.", Reason.KEY_REJECTED);
		}
		if (expiresOn != null && expiresOn.isBefore(LocalDate.now(clock))) {
			throw new GarminException("Dieser API-Key ist nach deinem Datum schon abgelaufen.", Reason.KEY_REJECTED);
		}
		byte[] encrypted = secrets().encrypt(key, owner(userId));
		client.token(key);
		repository.saveKey(userId, encrypted, expiresOn);
	}

	/** According to the date that the user has entered. */
	public boolean isExpired(GarminAccount account) {
		return account.expiresOn() != null && account.expiresOn().isBefore(LocalDate.now(clock));
	}

	/** In how many days it expires, empty if it already has or if there is still enough time. */
	public Optional<Long> expiresSoonInDays(GarminAccount account) {
		return Optional.ofNullable(account.expiresOn()).map(date -> ChronoUnit.DAYS.between(LocalDate.now(clock), date))
			.filter(days -> days >= 0 && days <= WARNING_DAYS);
	}

	public void removeKey(long userId) {
		stop(userId);
		repository.removeKey(userId);
	}

	public Optional<GarminProgress> progress(long userId) {
		return Optional.ofNullable(fetches.get(userId)).map(GarminFetch::progress);
	}

	/** Continues in the background. If there already is one running, nothing changes. */
	public void start(long userId) {
		fetches.compute(userId, (_, previous) -> {
			if (previous != null && previous.progress().state().isRunning()) {
				return previous;
			}
			GarminFetch fetch = new GarminFetch();
			Thread.ofVirtual().name("garmin-fetch-" + userId).start(() -> run(userId, fetch));
			return fetch;
		});
	}

	/** Waits until the fetch has ended, but not longer than given. */
	public void await(long userId, Duration timeout) throws InterruptedException {
		GarminFetch fetch = fetches.get(userId);
		if (fetch != null) {
			fetch.await(timeout);
		}
	}

	/** What has been fetched stays, the next time it continues from there. */
	public void stop(long userId) {
		GarminFetch fetch = fetches.get(userId);
		if (fetch != null) {
			fetch.stop();
		}
	}

	private void run(long userId, GarminFetch fetch) {
		try {
			fetchRides(userId, fetch);
			repository.fetched(userId);
			fetch.done();
		} catch (CancellationException e) {
			fetch.stopped();
		} catch (GarminException e) {
			fetch.fail(e.reason() == Reason.LIMITED ? limited() : e.getMessage(), e.reason() == Reason.KEY_REJECTED);
		} catch (StorageFullException e) {
			fetch.fail("Dein Speicherplatz ist voll. Lösche Touren oder Aufzeichnungen, die du nicht mehr brauchst.", false);
		} catch (RuntimeException e) {
			// for example because the user has been deleted
			LOG.warn("Could not fetch the rides of a user from Garmin", e);
			fetch.fail("Das hat nicht geklappt. Versuche es später noch einmal.", false);
		}
	}

	/** With the time, because it is shown until the next fetch, and nothing continues on its own. */
	private String limited() {
		return "Garmin hat den Import am " + TIME.format(ZonedDateTime.now(clock))
			+ " Uhr angehalten. Starte ihn später noch einmal, er macht dann dort weiter.";
	}

	private void fetchRides(long userId, GarminFetch fetch) {
		String key = repository.findKey(userId).flatMap(encrypted -> secrets().decrypt(encrypted, owner(userId)))
			.orElseThrow(() -> new GarminException("Trage deinen API-Key von Garmin neu ein.", Reason.KEY_REJECTED));
		String token = client.token(key);
		Set<String> known = sources.findIds(userId, Source.GARMIN);
		var rides = client.rides(token).stream().filter(ride -> !known.contains(String.valueOf(ride.id()))).toList();
		// rides on a trainer would not be visible on the map
		rides.stream().filter(ride -> !ride.located()).forEach(ride -> remember(userId, ride, null));
		var located = rides.stream().filter(GarminRide::located).toList();
		fetch.counted(located.size());
		int failures = 0;
		for (GarminRide ride : located) {
			fetch.checkStopped();
			String name = ride.name() == null ? "Fahrt ohne Namen" : ride.name();
			try {
				byte[] file = client.download(token, ride.id());
				failures = 0;
				Stored stored = importService.importFromDevice(userId, file, ride.name(), ride.bike());
				remember(userId, ride, stored.id());
				fetch.finished(stored.outcome());
			} catch (UnreadableFileException e) {
				fetch.unreadable(name);
			} catch (GarminException e) {
				if (e.reason() != Reason.FAILED || ++failures == MAX_FAILURES) {
					throw e;
				}
				fetch.unreadable(name);
			}
		}
	}

	private void remember(long userId, GarminRide ride, @Nullable Long recordingId) {
		sources.remember(userId, Source.GARMIN, String.valueOf(ride.id()), recordingId);
	}

	private SecretBox secrets() {
		if (secrets == null) {
			throw new GarminException("Wegelust ist nicht dafür eingerichtet, API-Keys zu speichern.", Reason.UNAVAILABLE);
		}
		return secrets;
	}

	private static String owner(long userId) {
		return "garmin/" + userId;
	}
}
