package de.wegelust.poi;

import de.wegelust.holiday.PublicHoliday;
import de.wegelust.poi.OpeningHours.State;
import de.wegelust.poi.OpeningHours.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class OpeningHoursTest {

	private static final Function<LocalDate, PublicHoliday> NO_HOLIDAY = _ -> PublicHoliday.NO;

	/** 2027-06-14 is a Monday. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"Mo-Sa 07:00-21:00 | 2027-06-14T06:59 | CLOSED",
		"Mo-Sa 07:00-21:00 | 2027-06-14T07:00 | OPEN",
		"Mo-Sa 07:00-21:00 | 2027-06-14T20:59 | OPEN",
		"Mo-Sa 07:00-21:00 | 2027-06-14T21:00 | CLOSED",
		"Mo-Sa 07:00-21:00 | 2027-06-20T12:00 | CLOSED",
		"24/7 | 2027-06-20T03:00 | OPEN",
		"closed | 2027-06-16T12:00 | CLOSED",
		"Mo-Fr 06:00-12:30,14:00-18:00; Sa 06:00-12:00 | 2027-06-15T13:00 | CLOSED",
		"Mo-Fr 06:00-12:30,14:00-18:00; Sa 06:00-12:00 | 2027-06-15T14:00 | OPEN",
		"Mo-Fr 06:00-12:30,14:00-18:00; Sa 06:00-12:00 | 2027-06-19T14:00 | CLOSED",
		// the later rule replaces the earlier one
		"Mo-Su 08:00-18:00; We 08:00-12:00 | 2027-06-16T15:00 | CLOSED",
		"Mo-Su 08:00-18:00; We off | 2027-06-16T10:00 | CLOSED",
		"Mo-Su 08:00-18:00; We 12:00-14:00 off | 2027-06-16T13:00 | CLOSED",
		"Mo-Su 08:00-18:00; We 12:00-14:00 off | 2027-06-16T15:00 | OPEN",
		"Mo-Fr 08:00-18:00, We 19:00-21:00 | 2027-06-16T10:00 | OPEN",
		"Mo-Fr 08:00-18:00, We 19:00-21:00 | 2027-06-16T20:00 | OPEN",
		// over the end of the week
		"Fr-Mo 10:00-18:00 | 2027-06-14T12:00 | OPEN",
		"Fr-Mo 10:00-18:00 | 2027-06-16T12:00 | CLOSED",
		// over midnight
		"Fr 18:00-02:00 | 2027-06-19T01:00 | OPEN",
		"Fr 18:00-02:00 | 2027-06-18T01:00 | CLOSED",
		"Fr 18:00-02:00 | 2027-06-19T02:00 | CLOSED",
		"Mo-Su 07:00-00:00 | 2027-06-16T23:59 | OPEN",
		// seasons
		"Apr-Oct: Mo-Su 10:00-18:00 | 2027-06-16T12:00 | OPEN",
		"Apr-Oct: Mo-Su 10:00-18:00 | 2027-11-16T12:00 | CLOSED",
		"Oct-Mar 10:00-16:00 | 2027-02-16T12:00 | OPEN",
		"Apr 15-Oct 03 | 2027-04-14T12:00 | CLOSED",
		"Apr 15-Oct 05 | 2027-04-15T12:00 | UNKNOWN",
		"Apr-Oct | 2027-06-16T12:00 | UNKNOWN",
		"Apr-Oct | 2027-12-14T12:00 | CLOSED",
		"Apr-Oct 24/7 | 2027-06-16T12:00 | OPEN",
		// only tells when it is closed
		"Nov-Jan off | 2027-01-12T12:00 | CLOSED",
		"Nov-Jan off | 2027-06-16T12:00 | UNKNOWN",
		"Mo-Su 08:00-18:00; Dec 24-26 off | 2027-12-25T12:00 | CLOSED",
		"Mo-Su 08:00-18:00; Dec 24-26 off | 2027-12-27T12:00 | OPEN",
		"Su off | 2027-06-16T12:00 | UNKNOWN",
		"Mo-Su,PH 08:00-18:00 | 2027-06-16T12:00 | OPEN",
		"Mo-Fr 17:00+ | 2027-06-16T16:00 | CLOSED",
		"Mo-Fr 17:00+ | 2027-06-16T18:00 | UNKNOWN",
	})
	void knowsWhenAPlaceIsOpen(String text, LocalDateTime time, State state) {
		assertThat(OpeningHours.parse(text).at(time, NO_HOLIDAY).state()).isEqualTo(state);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "nach Vereinbarung", "\"nach Vereinbarung\"", "sunrise-sunset", "week 1-53/2 Mo-Su 08:00-18:00",
		"Mo-Su 10:00-18:00 \"mit Anmeldung\"", "We[1] 08:00-18:00", "SH 08:00-18:00", "2027 Jun 08:00-18:00", "Mo-Su 08:00-18:00 unknown", ";;;", "{"})
	void doesNotGuessWhatItDoesNotUnderstand(String text) {
		// the first Wednesday of a month
		assertThat(OpeningHours.parse(text).at(LocalDateTime.parse("2027-06-02T12:00"), NO_HOLIDAY).state()).isEqualTo(State.UNKNOWN);
	}

	@Test
	void isUnknownWithoutAnyText() {
		assertThat(OpeningHours.parse(null).at(LocalDateTime.parse("2027-06-16T12:00"), NO_HOLIDAY)).isEqualTo(new Status(State.UNKNOWN, null, null));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		// on a holiday, and when it only is a possible one
		"Mo-Sa 07:00-21:00 | UNKNOWN | UNKNOWN",
		"Mo-Sa 07:00-21:00; PH off | CLOSED | UNKNOWN",
		"Mo-Sa 07:00-21:00; PH 11:00-13:00 | OPEN | UNKNOWN",
		"Mo-Sa 07:00-21:00; PH 08:00-10:00 | CLOSED | UNKNOWN",
		"PH,Mo-Su 07:00-21:00 | OPEN | OPEN",
		"Sa-Su 07:00-21:00 | CLOSED | CLOSED",
		"24/7 | OPEN | OPEN"})
	void onHolidaysOnlyTheTextCounts(String text, State holiday, State possible) {
		LocalDateTime thursday = LocalDateTime.parse("2027-05-27T12:00");

		assertThat(OpeningHours.parse(text).at(thursday, on(thursday, PublicHoliday.YES)).state()).isEqualTo(holiday);
		assertThat(OpeningHours.parse(text).at(thursday, on(thursday, PublicHoliday.POSSIBLE)).state()).isEqualTo(possible);
	}

	private static Function<LocalDate, PublicHoliday> on(LocalDateTime time, PublicHoliday holiday) {
		return date -> date.equals(time.toLocalDate()) ? holiday : PublicHoliday.NO;
	}

	@Test
	void tellsTheChangeBeforeAndAfter() {
		OpeningHours hours = OpeningHours.parse("Mo-Fr 08:00-18:00");

		assertThat(hours.at(LocalDateTime.parse("2027-06-16T17:50"), NO_HOLIDAY))
			.isEqualTo(new Status(State.OPEN, LocalDateTime.parse("2027-06-16T08:00"), LocalDateTime.parse("2027-06-16T18:00")));
		// over the weekend
		assertThat(hours.at(LocalDateTime.parse("2027-06-18T18:30"), NO_HOLIDAY))
			.isEqualTo(new Status(State.CLOSED, LocalDateTime.parse("2027-06-18T18:00"), LocalDateTime.parse("2027-06-21T08:00")));
		assertThat(hours.at(LocalDateTime.parse("2027-06-16T07:00"), NO_HOLIDAY).since()).isNull();
	}

	@Test
	void midnightIsNoChangeWhenItStaysOpen() {
		assertThat(OpeningHours.parse("24/7").at(LocalDateTime.parse("2027-06-16T12:00"), NO_HOLIDAY)).isEqualTo(new Status(State.OPEN, null, null));
	}

	@Test
	void tellsWhenItClosesSoon() {
		LocalDateTime time = LocalDateTime.parse("2027-06-16T17:45");
		assertThat(OpeningHours.parse("Mo-Fr 08:00-18:00").at(time, NO_HOLIDAY).closesWithin(time, 15)).isTrue();
		assertThat(OpeningHours.parse("Mo-Fr 08:00-18:01").at(time, NO_HOLIDAY).closesWithin(time, 15)).isFalse();
		assertThat(OpeningHours.parse("Mo-Fr 08:00-17:00").at(time, NO_HOLIDAY).closesWithin(time, 15)).isFalse();
	}
}
