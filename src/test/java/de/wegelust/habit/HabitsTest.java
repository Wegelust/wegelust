package de.wegelust.habit;

import de.wegelust.geo.Coordinate;
import de.wegelust.recording.RideEnds;
import org.jspecify.annotations.Nullable;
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

		assertHabits(HOME, List.of(WORK), List.of(WORK));
	}

	@Test
	void startsAndDestinationsDiffer() {
		for (int day = 1; day <= 12; day++) {
			ride(day, 8, HOME, day <= 6 ? LAKE : HOME);
			ride(day, 17, HOME, HOME);
		}

		assertHabits(HOME, List.of(), List.of(LAKE));
	}

	@Test
	void doesNotGuessWithFewDays() {
		for (int day = 1; day <= 9; day++) {
			ride(day, 10, HOME, HOME);
		}

		assertHabits(null, List.of(HOME), List.of(HOME));
	}

	@Test
	void doesNotGuessBetweenTwoPlaces() {
		for (int day = 1; day <= 20; day++) {
			Coordinate place = day % 2 == 0 ? HOME : LAKE;
			ride(day, 10, place, place);
		}

		assertThat(habits().home()).isNull();
		assertThat(habits().starts(null)).containsExactlyInAnyOrder(HOME, LAKE);
	}

	@Test
	void homeMovesAfterSomeWeeks() {
		for (int day = 1; day <= 60; day++) {
			ride(day, 10, HOME, HOME);
		}
		// a vacation
		for (int day = 61; day <= 75; day++) {
			ride(day, 10, LAKE, LAKE);
		}
		assertThat(habits().home()).isEqualTo(HOME);
		assertThat(habits().starts(HOME)).containsExactly(LAKE);

		ride(76, 10, LAKE, LAKE);
		assertThat(habits().home()).isEqualTo(LAKE);
	}

	@Test
	void recordingsMayBeginAroundTheCorner() {
		for (int day = 1; day <= 15; day++) {
			// about 150 m to the north
			Coordinate start = day % 5 == 0 ? new Coordinate(HOME.lon(), 49.0014) : HOME;
			ride(day, 10, start, HOME);
		}

		assertHabits(HOME, List.of(), List.of());
	}

	@Test
	void nothingWithoutRides() {
		assertHabits(null, List.of(), List.of());
	}

	private void assertHabits(@Nullable Coordinate home, List<Coordinate> starts, List<Coordinate> destinations) {
		Habits habits = habits();
		assertThat(habits.home()).isEqualTo(home);
		assertThat(habits.starts(home)).isEqualTo(starts);
		assertThat(habits.destinations(home)).isEqualTo(destinations);
	}

	private Habits habits() {
		return Habits.of(rides.stream().sorted(Comparator.comparing(RideEnds::startedAt)).toList(), ZONE);
	}

	private void ride(int day, int hour, Coordinate start, Coordinate end) {
		rides.add(new RideEnds(LocalDateTime.of(2026, 5, 1, hour, 0).plusDays(day - 1).atZone(ZONE).toInstant(), start, end));
	}
}
