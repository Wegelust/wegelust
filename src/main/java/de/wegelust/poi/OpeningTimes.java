package de.wegelust.poi;

import de.wegelust.poi.OpeningHours.Part;
import de.wegelust.poi.OpeningHours.Span;
import de.wegelust.poi.OpeningHours.State;
import org.jspecify.annotations.Nullable;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The opening hours of a whole year in words, because nobody knows yet on which day somebody will ride.
 *
 * @param summary  what is usual and what differs much, for example "7–20 Uhr, sonntags zu" or "10–22 Uhr, Nov–Jan zu"
 * @param periods  all days, each part of the year with other times on its own
 * @param complete whether the periods tell everything
 */
public record OpeningTimes(String summary, List<Period> periods, boolean complete) {

	private static final int DAY = 24 * 60;
	/** Shorter breaks are not worth telling. */
	private static final int MIN_BREAK = 60;
	/** A day that opens or closes so much earlier or later is told. */
	private static final int MUCH = 120;
	/** More of them could not be read at a glance. */
	private static final int MAX_EXCEPTIONS = 2;
	/** If it is open on so few days, these are told instead of those when it is closed. */
	private static final int FEW_DAYS = 3;
	/** The same for a year, about four months. */
	private static final int SHORT_SEASON_DAYS = 124;
	/** Anything shorter is a holiday and not a season. February is one. */
	private static final int MIN_SEASON_DAYS = 28;

	private static final String CLOSED = "zu";
	private static final String UNKNOWN_TIMES = "Uhrzeiten unbekannt";
	private static final int MIDSUMMER = LocalDate.of(2028, 7, 1).getDayOfYear() - 1;
	private static final List<String> MONTHS = List.of("Jan", "Feb", "März", "Apr", "Mai", "Juni", "Juli", "Aug", "Sep", "Okt", "Nov", "Dez");

	/**
	 * Empty if it is not clear for every day.
	 *
	 * @param type  decides whether it is worth telling that the times of day are not known
	 * @param today what applies now comes first
	 */
	public static Optional<OpeningTimes> of(@Nullable String text, PoiType type, LocalDate today) {
		OpeningHours all = OpeningHours.parse(text);
		OpeningHours hours = all.withoutMovableDays();
		if (hours.numberOfRules() == 0) {
			return Optional.empty();
		}
		List<Season> parts = seasons(hours);
		// when it is open is written there, but not understood
		if (parts.stream().anyMatch(season -> season.week() == null) && hours.mentionsTimes()) {
			return Optional.empty();
		}
		List<Season> seasons = merge(parts.stream().filter(season -> season.days() >= MIN_SEASON_DAYS).toList());
		if (seasons.stream().allMatch(Season::isClosed)) {
			seasons = parts;
		}
		if (seasons.size() == 1 && seasons.getFirst().week() == null) {
			return Optional.empty();
		}
		List<Season> usual = seasons;
		List<Season> breaks = parts.stream().filter(part -> part.days() < MIN_SEASON_DAYS && !usual.contains(part)).toList();

		List<Period> periods = Stream.concat(
			seasons.stream().sorted(Comparator.comparing(Season::isClosed)), breaks.stream()).map(Season::toPeriod).toList();
		boolean complete = hours.numberOfRules() == all.numberOfRules() && parts.stream().noneMatch(Season::holidaysDiffer);
		int day = MonthDay.from(today).atYear(2028).getDayOfYear() - 1;
		return Optional.of(new OpeningTimes(summarize(seasons, type, day), periods, complete));
	}

	private static List<Season> seasons(OpeningHours hours) {
		List<Part> usual = hours.year(false);
		List<Part> holidays = hours.year(true);
		List<Season> seasons = new ArrayList<>();
		for (int i = 0; i < usual.size(); i++) {
			int from = usual.get(i).from();
			int to = i + 1 < usual.size() ? usual.get(i + 1).from() : OpeningHours.DAYS_OF_YEAR;
			Map<DayOfWeek, List<Span>> week = simplify(usual.get(i).week());
			boolean known = week.values().stream().allMatch(OpeningTimes::isClear);
			Set<List<Span>> special = known && hours.mentionsHolidays() ? Set.copyOf(simplify(holidays.get(i).week()).values()) : Set.of();
			boolean clear = special.size() == 1 && isClear(special.iterator().next());
			seasons.add(new Season(from, to - from, known ? week : null,
				clear ? special.iterator().next() : null, !special.isEmpty() && !clear));
		}
		return merge(seasons);
	}

	/** Combines neighbours with the same times, also over the end of the year. What is between them counts as well. */
	private static List<Season> merge(List<Season> seasons) {
		List<Season> merged = new ArrayList<>();
		for (Season season : seasons) {
			if (!merged.isEmpty() && merged.getLast().isSame(season)) {
				Season last = merged.removeLast();
				merged.add(last.withDays(season.from() + season.days() - last.from()));
			} else {
				merged.add(season);
			}
		}
		if (merged.size() > 1 && merged.getFirst().isSame(merged.getLast())) {
			Season first = merged.removeFirst();
			Season last = merged.removeLast();
			merged.add(last.withDays(OpeningHours.DAYS_OF_YEAR - last.from() + first.from() + first.days()));
		}
		// nothing but short breaks are left out
		return merged.size() == 1 ? List.of(merged.getFirst().wholeYear()) : List.copyOf(merged);
	}

	private static String summarize(List<Season> seasons, PoiType type, int today) {
		List<Season> open = seasons.stream().filter(season -> !season.isClosed()).toList();
		if (open.isEmpty()) {
			return "geschlossen";
		}
		Season longest = open.stream().max(Comparator.comparingInt(Season::days)).orElseThrow();
		Season current = seasons.stream().filter(season -> season.contains(today)).findFirst().orElse(longest);
		if (open.size() == seasons.size()) {
			return summarizeAlwaysOpen(seasons, current);
		}
		String closed = join(seasons.stream().filter(Season::isClosed).map(Season::label).toList()) + " " + CLOSED;
		boolean unknown = open.stream().anyMatch(season -> season.week() == null);
		if (open.stream().mapToInt(Season::days).sum() <= SHORT_SEASON_DAYS) {
			String only = "nur " + join(open.stream().map(Season::label).toList());
			if (unknown) {
				return type.hasOpeningHours() ? only + ", " + UNKNOWN_TIMES : only;
			}
			String times = summarize(longest.week(), Set.of(), open.size() > 1, false);
			return only + ", " + (times.startsWith("nur ") ? times.substring(4) : times);
		}
		if (unknown) {
			return type.hasOpeningHours() ? closed + ", sonst " + UNKNOWN_TIMES : closed;
		}
		return current.isClosed() ? closed + ", sonst " + summarize(longest.week(), Set.of(), open.size() > 1, true)
			: summarize(current.week(), Set.of(), false, false) + ", " + closed;
	}

	/** What applies now, and the most important difference in the other part of the year. */
	private static String summarizeAlwaysOpen(List<Season> seasons, Season current) {
		if (seasons.size() != 2) {
			return summarize(current.week(), Set.of(), seasons.size() > 1, false);
		}
		Season other = seasons.getFirst() == current ? seasons.getLast() : seasons.getFirst();
		Set<DayOfWeek> closed = days(current.week(), List::isEmpty);
		Set<DayOfWeek> closedThen = days(other.week(), List::isEmpty);
		Set<DayOfWeek> onlyThen = days(other.week(), spans -> !spans.isEmpty());
		onlyThen.retainAll(closed);
		if (!onlyThen.isEmpty()) {
			return summarize(current.week(), onlyThen, false, false) + ", " + adverbs(onlyThen) + " nur " + other.label();
		}
		closedThen.removeAll(closed);
		if (!closedThen.isEmpty()) {
			return summarize(current.week(), Set.of(), false, false) + ", " + other.label() + " " + adverbs(closedThen) + " " + CLOSED;
		}
		List<Span> now = usual(current.week());
		List<Span> then = usual(other.week());
		if (now == null || then == null || !differsMuch(then, now)) {
			return summarize(current.week(), Set.of(), true, false);
		}
		boolean halves = Math.min(current.days(), other.days()) > SHORT_SEASON_DAYS;
		String when = !halves ? other.label() : other.contains(MIDSUMMER) ? "im Sommer" : "im Winter";
		return summarize(current.week(), Set.of(), false, false) + ", " + when + " " + difference(then, now);
	}

	/** The times of most days on which it is open, or null if there are none. */
	private static @Nullable List<Span> usual(Map<DayOfWeek, List<Span>> week) {
		Set<DayOfWeek> open = days(week, spans -> !spans.isEmpty());
		return open.stream().collect(Collectors.groupingBy(week::get, LinkedHashMap::new, Collectors.counting())).entrySet().stream()
			.filter(times -> times.getValue() * 2 > open.size()).map(Map.Entry::getKey).findFirst().orElse(null);
	}

	/**
	 * @param told       closed days that are told elsewhere
	 * @param mostly     whether it is different at other times of the year
	 * @param closedOnly whether only closed days are told, because the text is long enough
	 */
	private static String summarize(Map<DayOfWeek, List<Span>> week, Set<DayOfWeek> told, boolean mostly, boolean closedOnly) {
		Set<DayOfWeek> open = days(week, spans -> !spans.isEmpty());
		Set<DayOfWeek> closed = days(week, List::isEmpty);
		closed.removeAll(told);
		List<Span> usual = usual(week);
		if (open.size() <= FEW_DAYS && told.isEmpty()) {
			boolean same = open.stream().map(week::get).distinct().count() == 1;
			return "nur " + adverbs(open) + (same ? " " + times(week.get(open.iterator().next())) : "");
		}
		if (usual == null) {
			return "wechselnde Zeiten" + (closed.isEmpty() ? "" : ", " + adverbs(closed) + " " + CLOSED);
		}

		// closed days matter most
		Map<String, Set<DayOfWeek>> exceptions = new LinkedHashMap<>();
		if (!closed.isEmpty()) {
			exceptions.put(CLOSED, closed);
		}
		for (DayOfWeek day : open) {
			List<Span> spans = week.get(day);
			if (spans.equals(usual)) {
				continue;
			}
			if (!closedOnly && differsMuch(spans, usual)) {
				exceptions.computeIfAbsent(difference(spans, usual), _ -> EnumSet.noneOf(DayOfWeek.class)).add(day);
			} else {
				mostly = true;
			}
		}
		mostly |= exceptions.size() > MAX_EXCEPTIONS;
		String times = times(usual);
		return Stream.concat(Stream.of(mostly ? "meist " + times : times),
				exceptions.entrySet().stream().limit(MAX_EXCEPTIONS).map(exception -> adverbs(exception.getValue()) + " " + exception.getKey()))
			.collect(Collectors.joining(", "));
	}

	private static boolean differsMuch(List<Span> spans, List<Span> usual) {
		return Math.abs(spans.getFirst().from() - usual.getFirst().from()) >= MUCH || Math.abs(spans.getLast().to() - usual.getLast().to()) >= MUCH;
	}

	/** Only what is different, if it is otherwise the same as usual. */
	private static String difference(List<Span> spans, List<Span> usual) {
		if (spans.size() == 1 && !isAlways(spans) && !isAlways(usual)) {
			Span span = spans.getFirst();
			if (span.from() == usual.getFirst().from() && (usual.size() == 1 || span.to() <= usual.getFirst().to())) {
				return "bis " + clock(span.to()) + " Uhr";
			}
			if (span.to() == usual.getLast().to() && (usual.size() == 1 || span.from() >= usual.getLast().from())) {
				return "ab " + clock(span.from()) + " Uhr";
			}
		}
		return times(spans);
	}

	private static List<Line> lines(Map<DayOfWeek, List<Span>> week) {
		List<Line> lines = new ArrayList<>();
		DayOfWeek first = DayOfWeek.MONDAY;
		for (DayOfWeek day : DayOfWeek.values()) {
			if (day != DayOfWeek.SUNDAY && week.get(day).equals(week.get(day.plus(1)))) {
				continue;
			}
			String days = first == day ? shortName(day) : first == DayOfWeek.MONDAY && day == DayOfWeek.SUNDAY ? "Täglich"
				: shortName(first) + "–" + shortName(day);
			lines.add(new Line(days, times(week.get(day))));
			first = day.plus(1);
		}
		return lines;
	}

	private static boolean isClear(List<Span> spans) {
		return spans.stream().allMatch(span -> span.state() == State.OPEN);
	}

	/** In order and without short breaks. */
	private static Map<DayOfWeek, List<Span>> simplify(Map<DayOfWeek, List<Span>> week) {
		return week.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, day -> {
			List<Span> spans = new ArrayList<>();
			for (Span span : day.getValue().stream().sorted(Comparator.comparingInt(Span::from)).toList()) {
				if (!spans.isEmpty() && span.from() - spans.getLast().to() < MIN_BREAK && span.state() == spans.getLast().state()) {
					Span last = spans.removeLast();
					spans.add(new Span(last.from(), Math.max(last.to(), span.to()), last.state()));
				} else {
					spans.add(span);
				}
			}
			return List.copyOf(spans);
		}));
	}

	private static Set<DayOfWeek> days(Map<DayOfWeek, List<Span>> week, Predicate<List<Span>> condition) {
		return week.keySet().stream().filter(day -> condition.test(week.get(day)))
			.collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
	}

	private static boolean isAlways(List<Span> spans) {
		return spans.size() == 1 && spans.getFirst().from() == 0 && spans.getFirst().to() >= DAY;
	}

	private static String times(List<Span> spans) {
		if (spans.isEmpty()) {
			return "geschlossen";
		}
		if (isAlways(spans)) {
			return "rund um die Uhr";
		}
		return join(spans.stream().map(span -> clock(span.from()) + "–" + clock(span.to())).toList()) + " Uhr";
	}

	private static String clock(int minutes) {
		int ofDay = minutes > DAY ? minutes - DAY : minutes;
		return ofDay % 60 == 0 ? String.valueOf(ofDay / 60) : "%d:%02d".formatted(ofDay / 60, ofDay % 60);
	}

	private static String shortName(DayOfWeek day) {
		return name(day).substring(0, 2);
	}

	private static String name(DayOfWeek day) {
		return day.getDisplayName(TextStyle.FULL, Locale.GERMAN);
	}

	/** For example "montags und dienstags", or "montags bis mittwochs". */
	private static String adverbs(Set<DayOfWeek> days) {
		List<String> names = days.stream().sorted().map(day -> name(day).toLowerCase(Locale.GERMAN) + "s").toList();
		int first = days.stream().mapToInt(DayOfWeek::getValue).min().orElseThrow();
		int last = days.stream().mapToInt(DayOfWeek::getValue).max().orElseThrow();
		return days.size() > 2 && last - first == days.size() - 1 ? names.getFirst() + " bis " + names.getLast() : join(names);
	}

	private static String join(List<String> parts) {
		return parts.size() == 1 ? parts.getFirst() : String.join(", ", parts.subList(0, parts.size() - 1)) + " und " + parts.getLast();
	}

	/**
	 * A part of the year.
	 *
	 * @param from           the first day of the year, counted from 0
	 * @param days           how long it is, perhaps until the next year
	 * @param week           null if the times are not known
	 * @param holiday        the times on public holidays, null if they are not known
	 * @param holidaysDiffer if those cannot be told in one line
	 */
	private record Season(int from, int days, @Nullable Map<DayOfWeek, List<Span>> week, @Nullable List<Span> holiday, boolean holidaysDiffer) {

		private boolean isSame(Season other) {
			return Objects.equals(week, other.week) && Objects.equals(holiday, other.holiday) && holidaysDiffer == other.holidaysDiffer;
		}

		private Season withDays(int newDays) {
			return new Season(from, newDays, week, holiday, holidaysDiffer);
		}

		private Season wholeYear() {
			return new Season(0, OpeningHours.DAYS_OF_YEAR, week, holiday, holidaysDiffer);
		}

		private boolean isClosed() {
			return week != null && week.values().stream().allMatch(List::isEmpty);
		}

		private boolean contains(int day) {
			return Math.floorMod(day - from, OpeningHours.DAYS_OF_YEAR) < days;
		}

		/** For example "Nov–Jan" or "15. März–31. Okt". */
		private String label() {
			MonthDay first = OpeningHours.monthDay(from);
			MonthDay last = OpeningHours.monthDay((from + days - 1) % OpeningHours.DAYS_OF_YEAR);
			String start = MONTHS.get(first.getMonthValue() - 1);
			String end = MONTHS.get(last.getMonthValue() - 1);
			boolean sameMonth = first.getMonth() == last.getMonth() && days <= 31;
			if (first.getDayOfMonth() == 1 && last.getDayOfMonth() >= last.getMonth().minLength()) {
				return sameMonth ? start : start + "–" + end;
			}
			if (days == 1) {
				return first.getDayOfMonth() + ". " + start;
			}
			return first.getDayOfMonth() + "." + (sameMonth ? "" : " " + start) + "–" + last.getDayOfMonth() + ". " + end;
		}

		private Period toPeriod() {
			boolean wholeYear = days == OpeningHours.DAYS_OF_YEAR;
			if (!wholeYear && (week == null || isClosed())) {
				return new Period(null, List.of(new Line(label(), week == null ? UNKNOWN_TIMES : times(List.of()))));
			}
			List<Line> lines = new ArrayList<>(lines(week));
			if (holiday != null) {
				String days = holiday.equals(week.get(DayOfWeek.SUNDAY)) ? lines.removeLast().days() + ", Feiertage" : "Feiertage";
				lines.add(new Line(days, times(holiday)));
			}
			return new Period(wholeYear ? null : label(), List.copyOf(lines));
		}
	}

	/** @param title for example "Apr–Sep", null if the lines tell it themselves or it is the whole year */
	public record Period(@Nullable String title, List<Line> lines) {
	}

	/** @param days for example "Mo–Sa", or "Nov–Jan" */
	public record Line(String days, String times) {
	}
}
