package de.wegelust.habit;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.recording.RideEnds;
import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/**
 * Where somebody seems to live and which places they ride to.
 *
 * @param home null if the rides do not clearly tell that
 */
record Habits(@Nullable Coordinate home, List<Visits> places) {

	/** Recordings of the same place differ by the way to the road and by the reception. */
	private static final double SAME_PLACE_METERS = 200;
	/** Those next to each other would look the same in the list. */
	private static final double MIN_DISTANCE_METERS = 400;
	private static final int MIN_VISITS = 5;
	private static final int MIN_DAYS = 10;
	/** With rides. After somebody has moved, the new home is known after half of them, but not after a vacation. */
	private static final int RECENT_DAYS = 30;
	private static final int MAX_PLACES = 3;

	/**
	 * Home is where most days begin and also end. The number of rides would not tell that, because those who ride to work
	 * start there as often as at home.
	 *
	 * @param rides the oldest first
	 */
	static Habits of(List<RideEnds> rides, ZoneId zone) {
		List<Visits> places = group(rides);
		return new Habits(findHome(places, rides, zone), places);
	}

	/** @param home not one of them, also not what is next to it */
	List<Coordinate> starts(@Nullable Coordinate home) {
		return mostFrequent(home, Visits::starts);
	}

	List<Coordinate> destinations(@Nullable Coordinate home) {
		return mostFrequent(home, Visits::ends);
	}

	/** Whether they would be the same for a user. */
	static boolean isSame(Coordinate a, Coordinate b) {
		return Geo.distance(a, b) < MIN_DISTANCE_METERS;
	}

	private static @Nullable Coordinate findHome(List<Visits> places, List<RideEnds> rides, ZoneId zone) {
		NavigableMap<LocalDate, Integer> first = new TreeMap<>();
		NavigableMap<LocalDate, Integer> last = new TreeMap<>();
		for (int i = 0; i < rides.size(); i++) {
			LocalDate day = rides.get(i).startedAt().atZone(zone).toLocalDate();
			first.putIfAbsent(day, i);
			last.put(day, i);
		}
		if (first.size() < MIN_DAYS) {
			return null;
		}
		List<Integer> starts = List.copyOf(first.descendingMap().values());
		List<Integer> ends = List.copyOf(last.descendingMap().values());
		int count = Math.min(RECENT_DAYS, starts.size());
		// while it is not clear whether somebody has moved, the home is where it was before
		for (int from = 0; from + count <= starts.size(); from++) {
			List<Integer> recentStarts = starts.subList(from, from + count);
			List<Integer> recentEnds = ends.subList(from, from + count);
			Optional<Visits> home = places.stream()
				.filter(place -> isMajority(place.startsOf(), recentStarts) && isMajority(place.endsOf(), recentEnds))
				.findFirst();
			if (home.isPresent()) {
				return home.get().center();
			}
		}
		return null;
	}

	private static boolean isMajority(Set<Integer> visits, List<Integer> rides) {
		return rides.stream().filter(visits::contains).count() * 2 > rides.size();
	}

	private List<Coordinate> mostFrequent(@Nullable Coordinate home, ToIntFunction<Visits> count) {
		List<Coordinate> chosen = new ArrayList<>();
		places.stream()
			.filter(place -> count.applyAsInt(place) >= MIN_VISITS)
			.sorted(Comparator.comparingInt(count).reversed())
			.map(Visits::center)
			.filter(center -> home == null || !isSame(center, home))
			.forEach(center -> {
				if (chosen.size() < MAX_PLACES && chosen.stream().noneMatch(other -> isSame(center, other))) {
					chosen.add(center);
				}
			});
		return List.copyOf(chosen);
	}

	/** Takes the place with the most visits around it, then the next one from what is left. */
	private static List<Visits> group(List<RideEnds> rides) {
		int count = rides.size();
		List<Coordinate> points = new ArrayList<>(rides.stream().map(RideEnds::start).toList());
		rides.forEach(ride -> points.add(ride.end()));
		List<List<Integer>> neighbors = new ArrayList<>();
		points.forEach(_ -> neighbors.add(new ArrayList<>()));
		for (int i = 0; i < points.size(); i++) {
			neighbors.get(i).add(i);
			for (int j = i + 1; j < points.size(); j++) {
				if (Geo.distance(points.get(i), points.get(j)) < SAME_PLACE_METERS) {
					neighbors.get(i).add(j);
					neighbors.get(j).add(i);
				}
			}
		}
		List<Visits> places = new ArrayList<>();
		while (true) {
			Set<Integer> visits = Set.copyOf(neighbors.stream().max(Comparator.comparingInt(List::size)).orElse(List.of()));
			if (visits.size() < MIN_VISITS) {
				return places;
			}
			places.add(new Visits(center(visits.stream().map(points::get).toList()),
				visits.stream().filter(i -> i < count).collect(Collectors.toSet()),
				visits.stream().filter(i -> i >= count).map(i -> i - count).collect(Collectors.toSet())));
			visits.forEach(i -> neighbors.get(i).clear());
			neighbors.forEach(others -> others.removeIf(visits::contains));
		}
	}

	/** The median, because a few recordings only begin around the corner. */
	private static Coordinate center(List<Coordinate> points) {
		return new Coordinate(points.stream().mapToDouble(Coordinate::lon).sorted().skip(points.size() / 2).findFirst().orElseThrow(),
			points.stream().mapToDouble(Coordinate::lat).sorted().skip(points.size() / 2).findFirst().orElseThrow());
	}

	/** Which rides start and end at a place, by their index. */
	record Visits(Coordinate center, Set<Integer> startsOf, Set<Integer> endsOf) {

		int starts() {
			return startsOf.size();
		}

		int ends() {
			return endsOf.size();
		}
	}
}
