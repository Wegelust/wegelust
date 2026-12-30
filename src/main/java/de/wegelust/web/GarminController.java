package de.wegelust.web;

import de.wegelust.garmin.GarminAccount;
import de.wegelust.garmin.GarminProgress;
import de.wegelust.garmin.GarminService;
import de.wegelust.user.SignedInUser;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

/** Fetches rides from Garmin Connect. The page asks for the progress until it has ended. */
@RestController
@RequestMapping("/api/import/garmin")
class GarminController {

	/** Most of the time there are only a few new rides, and the first answer already contains the result. */
	private static final Duration FIRST_ANSWER = Duration.ofSeconds(3);

	private final GarminService garmin;
	private final Format format;

	GarminController(GarminService garmin, Format format) {
		this.garmin = garmin;
		this.format = format;
	}

	@GetMapping
	Status status(@AuthenticationPrincipal SignedInUser user) {
		GarminAccount account = garmin.account(user.id()).orElse(null);
		return new Status(account != null,
			account == null || account.lastFetchedAt() == null ? null : format.dateTime(account.lastFetchedAt()),
			garmin.progress(user.id()).orElse(null));
	}

	@PostMapping
	Status start(@AuthenticationPrincipal SignedInUser user) throws InterruptedException {
		if (garmin.account(user.id()).isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
		garmin.start(user.id());
		garmin.await(user.id(), FIRST_ANSWER);
		return status(user);
	}

	@DeleteMapping
	Status stop(@AuthenticationPrincipal SignedInUser user) throws InterruptedException {
		garmin.stop(user.id());
		garmin.await(user.id(), FIRST_ANSWER);
		return status(user);
	}

	/**
	 * @param connected     whether there is an API key
	 * @param lastFetchedAt when rides have been fetched the last time, even if not all of them
	 * @param progress      of the last fetch, null if there was none since the start of the application
	 */
	record Status(boolean connected, @Nullable String lastFetchedAt, @Nullable GarminProgress progress) {
	}
}
