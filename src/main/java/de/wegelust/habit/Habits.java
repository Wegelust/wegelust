package de.wegelust.habit;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.recording.RideEnds;
import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/**
 * Where somebody lives and which places they ride to.
 *
 * @param home null if the rides do not clearly tell that
 */
record Habits(@Nullable Coordinate home, List<Coordinate> starts, List<Coordinate> destinations) {

	/** Recordings of the same place differ by the way to the road and by the reception. */
	private static final double SAME_PLACE_METERS = 200;
	/** Those next to each other would look the same in the list. */
	private static final double MIN_DISTANCE_METERS = 400;
	private static final int MIN_VISITS = 5;
	private static final int MIN_DAYS = 10;
	private static final int MAX_PLACES = 3;

	/**
	 * Home is where most days begin and also end. The number of rides would not tell that, because those who ride to work
	 * start there as often as at home.
	 *
	 * @param rides    the oldest first
	 * @param withHome otherwise it is a place like all others
	 */
	static Habits of(List<RideEnds> rides, ZoneId zone, boolean withHome) {
		List<Visits> places = group(rides);
		Visits home = withHome ? findHome(places, rides, zone) : null;
		return new Habits(home == null ? null : home.center(),
			mostFrequent(places, home, Visits::starts), mostFrequent(places, home, Visits::ends));
	}

	private static @Nullable Visits findHome(List<Visits> places, List<RideEnds> rides, ZoneId zone) {
		Map<LocalDate, Integer> first = new TreeMap<>();
		Map<LocalDate, Integer> last = new TreeMap<>();
		for (int i = 0; i < rides.size(); i++) {
			LocalDate day = rides.get(i).startedAt().atZone(zone).toLocalDate();
			first.putIfAbsent(day, i);
			last.put(day, i);
		}
		if (first.size() < MIN_DAYS) {
			return null;
		}
		return places.stream()
			.filter(place -> isMajority(place.startsOf(), first.values()) && isMajority(place.endsOf(), last.values()))
			.findFirst().orElse(null);
	}

	private static boolean isMajority(Set<Integer> visits, Collection<Integer> rides) {
		return rides.stream().filter(visits::contains).count() * 2 > rides.size();
	}

	private static List<Coordinate> mostFrequent(List<Visits> places, @Nullable Visits home, ToIntFunction<Visits> count) {
		List<Coordinate> chosen = new ArrayList<>();
		places.stream()
			.filter(place -> place != home && count.applyAsInt(place) >= MIN_VISITS)
			.sorted(Comparator.comparingInt(count).reversed())
			.map(Visits::center)
			.filter(center -> home == null || Geo.distance(center, home.center()) >= MIN_DISTANCE_METERS)
			.forEach(center -> {
				if (chosen.size() < MAX_PLACES
						&& chosen.stream().allMatch(other -> Geo.distance(center, other) >= MIN_DISTANCE_METERS)) {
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
	private record Visits(Coordinate center, Set<Integer> startsOf, Set<Integer> endsOf) {

		int starts() {
			return startsOf.size();
		}

		int ends() {
			return endsOf.size();
		}
	}
}
