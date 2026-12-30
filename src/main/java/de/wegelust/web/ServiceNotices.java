package de.wegelust.web;

import de.wegelust.garmin.GarminAccount;
import de.wegelust.garmin.GarminService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Where users have to do something, so that their connected services keep working. */
@Component
class ServiceNotices {

	private final GarminService garmin;
	private final Format format;

	ServiceNotices(GarminService garmin, Format format) {
		this.garmin = garmin;
		this.format = format;
	}

	/** By the name of the service, only of those that need something. */
	Map<String, Notice> find(long userId) {
		Map<String, Notice> notices = new LinkedHashMap<>();
		if (garmin.isAvailable()) {
			garmin.account(userId).flatMap(this::ofGarmin).ifPresent(notice -> notices.put("Garmin", notice));
		}
		return notices;
	}

	/** All in one, as serious as the worst of them. */
	static Optional<Notice> summarize(Map<String, Notice> notices) {
		return notices.isEmpty() ? Optional.empty() : Optional.of(new Notice(notices.values().stream().anyMatch(Notice::error),
			notices.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue().text()).collect(Collectors.joining(". "))));
	}

	private Optional<Notice> ofGarmin(GarminAccount account) {
		if (garmin.isExpired(account)) {
			return Optional.of(new Notice(true, "Der API-Key ist abgelaufen"));
		}
		return garmin.expiresSoonInDays(account).map(days -> new Notice(false, "Der API-Key läuft " + format.inDays(days) + " ab"));
	}

	/** @param error whether it no longer works, otherwise it is a warning */
	record Notice(boolean error, String text) {
	}
}
