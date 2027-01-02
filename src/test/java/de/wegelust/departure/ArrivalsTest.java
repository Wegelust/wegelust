package de.wegelust.departure;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArrivalsTest {

	private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

	@Test
	void addsTheTimeForTheDistance() {
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-06-12T19:00"), BERLIN, 25, 70_700, List.of());

		assertThat(arrivals.at(0)).isEqualTo(time("2027-06-12T19:00+02:00"));
		assertThat(arrivals.at(25_000)).isEqualTo(time("2027-06-12T20:00+02:00"));
		assertThat(arrivals.at(50_000)).isEqualTo(time("2027-06-12T21:00+02:00"));
	}

	@Test
	void continuesAfterMidnight() {
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-06-12T23:00"), BERLIN, 20, 60_000, List.of());

		assertThat(arrivals.at(40_000)).isEqualTo(time("2027-06-13T01:00+02:00"));
	}

	@Test
	void countsTheHourThatIsMissingInSpring() {
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-03-28T01:00"), BERLIN, 20, 60_000, List.of());

		assertThat(arrivals.at(40_000)).isEqualTo(time("2027-03-28T04:00+02:00"));
	}

	@Test
	void everyDayStartsAtTheSameTimeEvenWhenTheClocksChange() {
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-03-27T09:00"), BERLIN, 20, 200_000,
			List.of(new RideDay(1, 0, 100_000), new RideDay(2, 100_000, 200_000)));

		assertThat(arrivals.at(arrivals.days().get(1), 100_000)).isEqualTo(time("2027-03-28T09:00+02:00"));
		assertThat(arrivals.at(120_000)).isEqualTo(time("2027-03-28T10:00+02:00"));
	}

	@Test
	void theEndOfADayIsInTheEvening() {
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-06-12T09:00"), BERLIN, 20, 200_000,
			List.of(new RideDay(1, 0, 100_000), new RideDay(2, 100_000, 200_000)));

		assertThat(arrivals.at(100_000)).isEqualTo(time("2027-06-12T14:00+02:00"));
	}

	@Test
	void countsDaysOfRest() {
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-06-12T09:00"), BERLIN, 20, 200_000,
			List.of(new RideDay(1, 0, 100_000), new RideDay(4, 100_000, 200_000)));

		assertThat(arrivals.at(120_000)).isEqualTo(time("2027-06-15T10:00+02:00"));
	}

	@Test
	void theLastDayEndsWithTheRoute() {
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-06-12T09:00"), BERLIN, 20, 200_010,
			List.of(new RideDay(1, 0, 100_000), new RideDay(2, 100_000, 199_990)));

		assertThat(arrivals.days().getLast().toMeters()).isEqualTo(200_010);
	}

	@Test
	void refusesDaysThatDoNotFollowEachOther() {
		LocalDateTime departure = LocalDateTime.parse("2027-06-12T09:00");
		assertThatThrownBy(() -> Arrivals.of(departure, BERLIN, 20, 200_000, List.of(new RideDay(2, 0, 100_000), new RideDay(1, 100_000, 200_000))))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Arrivals.of(departure, BERLIN, 20, 200_000, List.of(new RideDay(1, 0, 100_000), new RideDay(2, 100_000, 50_000))))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void suggestsTheNextFullHour() {
		assertThat(DepartureTime.of(null, LocalDateTime.parse("2027-06-12T10:20"))).isEqualTo("2027-06-12T11:00");
		assertThat(DepartureTime.of(null, LocalDateTime.parse("2027-06-12T16:59"))).isEqualTo("2027-06-12T17:00");
	}

	@Test
	void suggestsTheNextMorningInTheEvening() {
		assertThat(DepartureTime.of(null, LocalDateTime.parse("2027-06-30T17:00"))).isEqualTo("2027-07-01T09:00");
		assertThat(DepartureTime.of(null, LocalDateTime.parse("2027-12-31T23:30"))).isEqualTo("2028-01-01T09:00");
	}

	@Test
	void suggestsSomethingElseWhenTheDepartureIsOver() {
		LocalDateTime now = LocalDateTime.parse("2027-06-12T10:20:30");
		assertThat(DepartureTime.of(LocalDateTime.parse("2027-06-12T10:19"), now)).isEqualTo("2027-06-12T11:00");
		assertThat(DepartureTime.of(LocalDateTime.parse("2027-06-12T10:20"), now)).isEqualTo("2027-06-12T10:20");
	}

	private static ZonedDateTime time(String text) {
		return ZonedDateTime.parse(text).withZoneSameInstant(BERLIN);
	}
}
