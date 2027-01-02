package de.wegelust.poi;

import ch.poole.openinghoursparser.DateRange;
import ch.poole.openinghoursparser.DateWithOffset;
import ch.poole.openinghoursparser.Holiday;
import ch.poole.openinghoursparser.OpeningHoursParseException;
import ch.poole.openinghoursparser.OpeningHoursParser;
import ch.poole.openinghoursparser.Rule;
import ch.poole.openinghoursparser.RuleModifier;
import ch.poole.openinghoursparser.TimeSpan;
import ch.poole.openinghoursparser.TokenMgrError;
import ch.poole.openinghoursparser.WeekDayRange;
import de.wegelust.holiday.PublicHoliday;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * Tells whether a place is open, from the text in OpenStreetMap. Weekdays, times, months and closed days are understood, everything
 * else is unknown. So are public holidays, unless the text mentions them.
 */
public final class OpeningHours {

	private static final int DAY = 24 * 60;
	/** No change is searched later than that. */
	private static final int DAYS_AHEAD = 7;

	/** Empty if nothing can be told at all. */
	private final List<Rule> rules;

	private OpeningHours(List<Rule> rules) {
		this.rules = rules;
	}

	public static OpeningHours parse(@Nullable String text) {
		if (text == null || text.isBlank()) {
			return new OpeningHours(List.of());
		}
		try {
			return new OpeningHours(new OpeningHoursParser(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))).rules(false));
		} catch (OpeningHoursParseException | TokenMgrError | RuntimeException e) {
			// written by hand, so there is everything
			return new OpeningHours(List.of());
		}
	}

	/**
	 * At the local time of the place.
	 *
	 * @param holidays tells whether a day is a public holiday there
	 */
	public Status at(LocalDateTime time, Function<LocalDate, PublicHoliday> holidays) {
		if (rules.isEmpty()) {
			return new Status(State.UNKNOWN, null, null);
		}
		LocalDate today = time.toLocalDate();
		int minute = time.getHour() * 60 + time.getMinute();
		// in minutes of today, the one before may last until this morning
		List<Span> spans = new ArrayList<>();
		for (int day = -1; day <= DAYS_AHEAD; day++) {
			int offset = day * DAY;
			on(today.plusDays(day), holidays).forEach(span -> spans.add(new Span(span.from() + offset, span.to() + offset, span.state())));
		}
		State state = stateAt(spans, minute);
		int[] changes = spans.stream().flatMapToInt(span -> IntStream.of(span.from(), span.to()))
			.filter(change -> change < DAYS_AHEAD * DAY && stateAt(spans, change) != stateAt(spans, change - 1)).sorted().toArray();
		LocalDateTime midnight = today.atStartOfDay();
		return new Status(state,
			IntStream.of(changes).filter(change -> change <= minute && change >= 0).max().stream().mapToObj(midnight::plusMinutes).findFirst().orElse(null),
			IntStream.of(changes).filter(change -> change > minute).min().stream().mapToObj(midnight::plusMinutes).findFirst().orElse(null));
	}

	private static State stateAt(List<Span> spans, int minute) {
		State state = State.CLOSED;
		for (Span span : spans) {
			if (span.from() <= minute && minute < span.to()) {
				if (span.state() == State.OPEN) {
					return State.OPEN;
				}
				state = State.UNKNOWN;
			}
		}
		return state;
	}

	/** When it is open on a day, in minutes from its beginning. It may last until the next day. */
	private List<Span> on(LocalDate date, Function<LocalDate, PublicHoliday> holidays) {
		List<Span> usual = on(date, false);
		PublicHoliday holiday = holidays.apply(date);
		if (holiday == PublicHoliday.NO) {
			return usual;
		}
		if (rules.stream().anyMatch(rule -> rule.getHolidays() != null)) {
			List<Span> special = on(date, true);
			return holiday == PublicHoliday.YES || special.equals(usual) ? special : List.of(Span.unknown());
		}
		// most are closed, but nobody has written that down
		boolean always = rules.size() == 1 && rules.getFirst().isTwentyfourseven();
		return usual.isEmpty() || always ? usual : List.of(Span.unknown());
	}

	/** A rule replaces those before it, unless it is an addition. */
	private List<Span> on(LocalDate date, boolean holiday) {
		List<Span> spans = new ArrayList<>();
		boolean matched = false;
		for (Rule rule : rules) {
			if (rule.isFallBack() && matched) {
				continue;
			}
			Match match = match(rule, date, holiday);
			if (match == Match.NO) {
				continue;
			}
			matched = true;
			if (match == Match.UNKNOWN) {
				spans.clear();
				spans.add(Span.unknown());
				continue;
			}
			RuleModifier modifier = rule.getModifier();
			if (isOff(modifier) && rule.getTimes() != null) {
				spans = without(spans, spans(rule, State.OPEN));
				continue;
			}
			if (!rule.isAdditive()) {
				spans.clear();
			}
			if (!isOff(modifier)) {
				spans.addAll(spans(rule, modifier == null || modifier.getModifier() == RuleModifier.Modifier.OPEN && modifier.getComment() == null
					? State.OPEN : State.UNKNOWN));
			}
		}
		return spans;
	}

	private static boolean isOff(@Nullable RuleModifier modifier) {
		return modifier != null && (modifier.getModifier() == RuleModifier.Modifier.OFF || modifier.getModifier() == RuleModifier.Modifier.CLOSED);
	}

	private static List<Span> without(List<Span> spans, List<Span> closed) {
		List<Span> rest = spans;
		for (Span gap : closed) {
			List<Span> parts = new ArrayList<>();
			for (Span span : rest) {
				if (gap.state() == State.UNKNOWN) {
					// when it closes is not clear
					parts.add(new Span(span.from(), span.to(), State.UNKNOWN));
					continue;
				}
				if (span.from() < gap.from()) {
					parts.add(new Span(span.from(), Math.min(span.to(), gap.from()), span.state()));
				}
				if (span.to() > gap.to()) {
					parts.add(new Span(Math.max(span.from(), gap.to()), span.to(), span.state()));
				}
			}
			rest = parts;
		}
		return new ArrayList<>(rest);
	}

	private static List<Span> spans(Rule rule, State state) {
		if (rule.isTwentyfourseven()) {
			return List.of(new Span(0, DAY, state));
		}
		if (rule.getTimes() == null) {
			// many campsites only tell their season
			return List.of(Span.unknown());
		}
		List<Span> spans = new ArrayList<>();
		for (TimeSpan time : rule.getTimes()) {
			if (time.getStartEvent() != null || time.getEndEvent() != null || time.getInterval() != 0 || time.getStart() < 0) {
				return List.of(Span.unknown());
			}
			int end = time.getEnd();
			if (end >= 0) {
				// over midnight
				end = end <= time.getStart() ? end + DAY : end;
				spans.add(new Span(time.getStart(), end, state));
			} else if (!time.isOpenEnded()) {
				return List.of(Span.unknown());
			}
			if (time.isOpenEnded()) {
				int from = Math.max(time.getStart(), end);
				spans.add(new Span(from, Math.max(DAY, from), State.UNKNOWN));
			}
		}
		return spans;
	}

	private static Match match(Rule rule, LocalDate date, boolean holiday) {
		if (rule.getYears() != null || rule.getWeeks() != null) {
			return Match.UNKNOWN;
		}
		Match dates = matchDates(rule.getDates(), date);
		if (dates == Match.NO) {
			return Match.NO;
		}
		Match days = matchDays(rule, date, holiday);
		return days == Match.YES ? dates : days;
	}

	private static Match matchDates(@Nullable List<DateRange> ranges, LocalDate date) {
		if (ranges == null) {
			return Match.YES;
		}
		Match result = Match.NO;
		for (DateRange range : ranges) {
			DateWithOffset start = range.getStartDate();
			DateWithOffset end = range.getEndDate() == null ? start : range.getEndDate();
			if (range.getInterval() != 0 || !isSimple(start) || !isSimple(end)) {
				result = Match.UNKNOWN;
				continue;
			}
			int day = date.getMonthValue() * 100 + date.getDayOfMonth();
			int from = (start.getMonth().ordinal() + 1) * 100 + (start.getDay() > 0 ? start.getDay() : 1);
			int to = (end.getMonth().ordinal() + 1) * 100 + (end.getDay() > 0 ? end.getDay() : 31);
			if (from <= to ? from <= day && day <= to : day >= from || day <= to) {
				return Match.YES;
			}
		}
		return result;
	}

	private static boolean isSimple(DateWithOffset date) {
		return date.getMonth() != null && date.getYear() < 0 && date.getVarDate() == null && date.getNthWeekDay() == null
			&& date.getWeekDayOffset() == null && date.getDayOffset() == 0 && !date.isOpenEnded();
	}

	private static Match matchDays(Rule rule, LocalDate date, boolean holiday) {
		if (rule.getDays() == null && rule.getHolidays() == null) {
			return Match.YES;
		}
		Match result = Match.NO;
		if (rule.getHolidays() != null) {
			for (Holiday day : rule.getHolidays()) {
				if (day.getType() != Holiday.Type.PH || day.getOffset() != 0 || !day.getUseAsWeekDay()) {
					// school holidays, or the day after a public one
					result = Match.UNKNOWN;
				} else if (holiday) {
					return Match.YES;
				}
			}
		}
		if (rule.getDays() != null) {
			int day = date.getDayOfWeek().ordinal();
			for (WeekDayRange range : rule.getDays()) {
				int from = range.getStartDay().ordinal();
				int to = range.getEndDay() == null ? from : range.getEndDay().ordinal();
				if (from <= to ? day < from || day > to : day < from && day > to) {
					continue;
				}
				if (range.getNths() == null && range.getOffset() == 0) {
					return Match.YES;
				}
				result = Match.UNKNOWN;
			}
		}
		return result;
	}

	public enum State {
		OPEN, CLOSED, UNKNOWN
	}

	private enum Match {
		YES, NO, UNKNOWN
	}

	/**
	 * @param since when it has opened or closed on the same day, otherwise null
	 * @param until the next change, null if it is not within a week
	 */
	public record Status(State state, @Nullable LocalDateTime since, @Nullable LocalDateTime until) {

		/** If it is open, but not for much longer. */
		public boolean closesWithin(LocalDateTime time, int minutes) {
			return state == State.OPEN && until != null && ChronoUnit.MINUTES.between(time, until) <= minutes;
		}
	}

	private record Span(int from, int to, State state) {

		static Span unknown() {
			return new Span(0, DAY, State.UNKNOWN);
		}
	}
}
