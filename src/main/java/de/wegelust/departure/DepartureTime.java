package de.wegelust.departure;

import org.jspecify.annotations.Nullable;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

/** When a ride begins. It is never stored, because it would tell when somebody is not at home. */
public final class DepartureTime {

	/** From then on hardly anybody starts on the same day. */
	private static final LocalTime LATEST = LocalTime.of(17, 0);
	private static final LocalTime MORNING = LocalTime.of(9, 0);

	private DepartureTime() {
	}

	/** What the user has entered, unless it is over in the meantime. Otherwise a suggestion. */
	public static LocalDateTime of(@Nullable LocalDateTime entered, LocalDateTime now) {
		return entered == null || entered.isBefore(now.truncatedTo(ChronoUnit.MINUTES)) ? suggest(now) : entered;
	}

	/** The next full hour, or the next morning. */
	static LocalDateTime suggest(LocalDateTime now) {
		if (!now.toLocalTime().isBefore(LATEST)) {
			return now.toLocalDate().plusDays(1).atTime(MORNING);
		}
		return now.truncatedTo(ChronoUnit.HOURS).plusHours(1);
	}
}
