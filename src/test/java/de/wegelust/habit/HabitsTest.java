package de.wegelust.habit;

import de.wegelust.geo.Coordinate;
import de.wegelust.recording.RideEnds;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HabitsTest {

	private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
	private static final Coordinate HOME = new Coordinate(8.40, 49.00);
	private static final Coordinate WORK = new Coordinate(8.45, 49.00);
	private static final Coordinate LAKE = new Coordinate(8.40, 49.10);

	private final List<RideEnds> rides = new ArrayList<>();

	@Test
	void homeIsWhereTheDaysBeginAndEnd() {
		for (int day = 1; day <= 12; day++) {
			ride(day, 8, HOME, WORK);
			ride(day, 17, WORK, HOME);
		}
		// more rides start at work than at home
		for (int day = 1; day <= 6; day++) {
			ride(day, 12, WORK, WORK);
		}

		Habits habits = habits(true);

		assertThat(habits.home()).isEqualTo(HOME);
		assertThat(habits.starts()).containsExactly(WORK);
		assertThat(habits.destinations()).containsExactly(WORK);
	}

	@Test
	void startsAndDestinationsDiffer() {
		for (int day = 1; day <= 12; day++) {
			ride(day, 8, HOME, day <= 6 ? LAKE : HOME);
			ride(day, 17, HOME, HOME);
		}

		assertThat(habits(true)).isEqualTo(new Habits(HOME, List.of(), List.of(LAKE)));
	}

	@Test
	void doesNotGuessWithFewDays() {
		for (int day = 1; day <= 9; day++) {
			ride(day, 10, HOME, HOME);
		}

		assertThat(habits(true)).isEqualTo(new Habits(null, List.of(HOME), List.of(HOME)));
	}

	@Test
	void doesNotGuessBetweenTwoPlaces() {
		for (int day = 1; day <= 20; day++) {
			Coordinate place = day % 2 == 0 ? HOME : LAKE;
			ride(day, 10, place, place);
		}

		Habits habits = habits(true);

		assertThat(habits.home()).isNull();
		assertThat(habits.starts()).containsExactlyInAnyOrder(HOME, LAKE);
	}

	@Test
	void sharedAccountHasNoHome() {
		for (int day = 1; day <= 12; day++) {
			ride(day, 10, HOME, HOME);
		}

		assertThat(habits(false)).isEqualTo(new Habits(null, List.of(HOME), List.of(HOME)));
	}

	@Test
	void recordingsMayBeginAroundTheCorner() {
		for (int day = 1; day <= 15; day++) {
			// about 150 m to the north
			Coordinate start = day % 5 == 0 ? new Coordinate(HOME.lon(), 49.0014) : HOME;
			ride(day, 10, start, HOME);
		}

		assertThat(habits(true)).isEqualTo(new Habits(HOME, List.of(), List.of()));
	}

	@Test
	void nothingWithoutRides() {
		assertThat(habits(true)).isEqualTo(new Habits(null, List.of(), List.of()));
	}

	private Habits habits(boolean withHome) {
		return Habits.of(rides.stream().sorted(Comparator.comparing(RideEnds::startedAt)).toList(), ZONE, withHome);
	}

	private void ride(int day, int hour, Coordinate start, Coordinate end) {
		rides.add(new RideEnds(LocalDateTime.of(2026, 5, day, hour, 0).atZone(ZONE).toInstant(), start, end));
	}
}
