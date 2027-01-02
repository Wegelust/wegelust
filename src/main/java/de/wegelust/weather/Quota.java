package de.wegelust.weather;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** How many cells may still be requested. Every cell counts for Open-Meteo, not every request. */
class Quota {

	/** Less than the 600 that are allowed. */
	private static final int PER_MINUTE = 400;
	/** All visitors of the demo together, so that they never use up the minute of the others. */
	private static final int PER_MINUTE_FOR_DEMO = 100;
	private static final Duration PAUSE = Duration.ofMinutes(1);

	private final InstantSource clock;
	private final int perDay;
	private final int perDayForDemo;
	/** The rest is left for the weather on the route, which matters most. */
	private final int perDayForArea;

	private LocalDate day = LocalDate.EPOCH;
	private int today;
	private int todayByDemo;
	private Instant minute = Instant.EPOCH;
	private int thisMinute;
	private int thisMinuteByDemo;
	private Instant pausedUntil = Instant.EPOCH;

	Quota(InstantSource clock, int perDay) {
		this.clock = clock;
		this.perDay = perDay;
		this.perDayForDemo = perDay / 8;
		this.perDayForArea = perDay - perDay / 4;
	}

	/** Returns whether the cells may be requested, then they are counted. */
	synchronized boolean take(int cells, boolean demo, Purpose purpose) {
		Instant now = clock.instant();
		LocalDate date = LocalDate.ofInstant(now, ZoneOffset.UTC);
		if (!date.equals(day)) {
			day = date;
			today = 0;
			todayByDemo = 0;
		}
		if (!now.isBefore(minute.plus(Duration.ofMinutes(1)))) {
			minute = now;
			thisMinute = 0;
			thisMinuteByDemo = 0;
		}
		if (now.isBefore(pausedUntil) || thisMinute + cells > PER_MINUTE
			|| today + cells > (purpose == Purpose.AREA ? perDayForArea : perDay)
			|| demo && (todayByDemo + cells > perDayForDemo || thisMinuteByDemo + cells > PER_MINUTE_FOR_DEMO)) {
			return false;
		}
		today += cells;
		thisMinute += cells;
		if (demo) {
			todayByDemo += cells;
			thisMinuteByDemo += cells;
		}
		return true;
	}

	/** After an error, so that nobody waits for a provider that does not answer. */
	synchronized void pause() {
		pausedUntil = clock.instant().plus(PAUSE);
	}

	/** What the cells are for. */
	enum Purpose {
		ROUTE, AREA
	}
}
