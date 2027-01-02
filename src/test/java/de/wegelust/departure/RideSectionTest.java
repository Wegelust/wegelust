package de.wegelust.departure;

import de.wegelust.departure.Daylight.Light;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RideSectionTest {

	private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

	@Test
	void splitsTheLineIntoKilometersWithTheirDirection() {
		List<Coordinate> east = List.of(new Coordinate(8, 49, null), new Coordinate(8.5, 49, null));
		double length = Geo.length(east);

		List<RideSection> sections = RideSection.of(east, arrivals("2027-06-12T09:00", length));

		assertThat(sections).hasSize((int) Math.round(length / 1000));
		assertThat(sections.getFirst().fromMeters()).isZero();
		assertThat(sections.getLast().toMeters()).isCloseTo(length, within(0.1));
		assertThat(sections).allSatisfy(section -> {
			assertThat(section.east()).isCloseTo(1, within(0.01));
			assertThat(section.north()).isCloseTo(0, within(0.01));
		});
		assertThat(sections.get(18).place().lon()).isCloseTo(8.257, within(0.01));
	}

	@Test
	void directionsOfHairpinsCancelEachOther() {
		List<Coordinate> hairpins = new ArrayList<>();
		for (int i = 0; i <= 20; i++) {
			hairpins.add(new Coordinate(8 + (i % 2) * 0.0015, 49 + i * 0.00002, null));
		}

		RideSection section = RideSection.of(hairpins, arrivals("2027-06-12T09:00", Geo.length(hairpins))).getFirst();

		assertThat(Math.hypot(section.east(), section.north())).isLessThan(0.1);
	}

	@Test
	void findsTheSunset() {
		// Heidelberg, where the sun sets at 21:32 on that day
		List<Coordinate> line = List.of(new Coordinate(8.7, 49.41, null), new Coordinate(9.3, 49.41, null));
		Arrivals arrivals = arrivals("2027-06-12T20:00", Geo.length(line));

		List<Daylight.Change> changes = Daylight.changes(RideSection.of(line, arrivals), arrivals);

		assertThat(changes).singleElement().satisfies(change -> {
			assertThat(change.sunrise()).isFalse();
			assertThat(change.time().toLocalTime()).isBetween(LocalTime.of(21, 26), LocalTime.of(21, 36));
		});
	}

	@Test
	void knowsDuskAndDarkness() {
		Coordinate heidelberg = new Coordinate(8.7, 49.41, null);
		assertThat(Daylight.at(heidelberg, time("2027-06-12T12:00"))).isEqualTo(Light.DAY);
		assertThat(Daylight.at(heidelberg, time("2027-06-12T21:50"))).isEqualTo(Light.DUSK);
		assertThat(Daylight.at(heidelberg, time("2027-06-12T23:30"))).isEqualTo(Light.DARK);
		assertThat(Daylight.at(heidelberg, time("2027-12-12T16:20"))).isEqualTo(Light.DAY);
		assertThat(Daylight.at(heidelberg, time("2027-12-12T17:30"))).isEqualTo(Light.DARK);
	}

	@Test
	void nightsBetweenTwoDaysAreNoSunset() {
		List<Coordinate> line = List.of(new Coordinate(8.7, 49.41, null), new Coordinate(9.3, 49.41, null));
		double length = Geo.length(line);
		Arrivals arrivals = Arrivals.of(LocalDateTime.parse("2027-06-12T09:00"), BERLIN, 20, length,
			List.of(new RideDay(1, 0, length / 2), new RideDay(2, length / 2, length)));

		List<RideSection> sections = RideSection.of(line, arrivals);

		assertThat(Daylight.changes(sections, arrivals)).isEmpty();
		assertThat(sections.stream().map(section -> section.middle().toLocalDate()).distinct()).hasSize(2);
	}

	private static Arrivals arrivals(String departure, double length) {
		return Arrivals.of(LocalDateTime.parse(departure), BERLIN, 20, length, List.of());
	}

	private static ZonedDateTime time(String text) {
		return LocalDateTime.parse(text).atZone(BERLIN);
	}
}
