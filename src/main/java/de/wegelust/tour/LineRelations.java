package de.wegelust.tour;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.LongFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * How the lines of a user relate to each other. Comparing them takes long, so {@link #update} only compares those that
 * are new or have changed. All others keep their color.
 *
 * @param rides hashes of the lines by the id of the ride
 * @param tours hashes of the lines by the id of the tour
 * @param ways  one for all rides along the same way, with the id of the ride that represents it
 * @param plans one for each tour
 */
record LineRelations(SortedMap<Long, String> rides, SortedMap<Long, String> tours, List<Related> ways, List<Related> plans) {

	static final int COLORS = 4;
	static final LineRelations NONE = new LineRelations(new TreeMap<>(), new TreeMap<>(), List.of(), List.of());

	/**
	 * @param color    from 0 to 3
	 * @param rides    the rides along this line, both cover each other. Passing a short tour on a long ride is not enough
	 * @param covering all rides that cover this line, also the longer ones
	 * @param plans    other tours along this line
	 */
	record Related(long id, int color, List<Long> rides, List<Long> covering, List<Long> plans) {

		/** The line that is ridden most is on top. Several plans of the same tour count like rides. */
		int weight() {
			return covering.size() + plans.size();
		}

		private Related without(Collection<Long> goneRides, Collection<Long> goneTours) {
			return new Related(id, color, except(rides, goneRides), except(covering, goneRides), except(plans, goneTours));
		}

		private static List<Long> except(List<Long> ids, Collection<Long> gone) {
			// a copy that can be changed
			return new ArrayList<>(ids.stream().filter(id -> !gone.contains(id)).toList());
		}

		private Related sorted() {
			return new Related(id, color, rides.stream().sorted().toList(), covering.stream().sorted().toList(), plans.stream().sorted().toList());
		}
	}

	boolean isUpToDate(Map<Long, String> currentRides, Map<Long, String> currentTours) {
		return rides.equals(currentRides) && tours.equals(currentTours);
	}

	/**
	 * @param currentRides hashes of the lines of all rides by id, likewise currentTours
	 * @param rideLines    called for the rides whose lines are needed, likewise tourLines
	 */
	LineRelations update(SortedMap<Long, String> currentRides, SortedMap<Long, String> currentTours,
						 LongFunction<ComparableLine> rideLines, LongFunction<ComparableLine> tourLines) {
		Set<Long> goneRides = changed(rides, currentRides);
		Set<Long> goneTours = changed(tours, currentTours);
		List<Related> newWays = keep(ways, goneRides, goneRides, goneTours);
		List<Related> newPlans = keep(plans, goneTours, goneRides, goneTours);

		// also those whose way was represented by a ride that is gone
		Set<Long> known = newWays.stream().flatMap(way -> way.rides.stream()).collect(Collectors.toCollection(TreeSet::new));
		Set<Long> added = currentRides.keySet().stream().filter(id -> !known.contains(id)).collect(Collectors.toCollection(TreeSet::new));
		newWays.forEach(way -> way.covering.removeAll(added));
		newPlans.forEach(plan -> {
			plan.rides.removeAll(added);
			plan.covering.removeAll(added);
		});
		for (long id : added) {
			addRide(id, known, newWays, newPlans, rideLines, tourLines);
		}
		Set<Long> planned = newPlans.stream().map(Related::id).collect(Collectors.toSet());
		for (long id : currentTours.keySet()) {
			if (!planned.contains(id)) {
				addTour(id, known, newPlans, rideLines, tourLines);
			}
		}
		return new LineRelations(new TreeMap<>(currentRides), new TreeMap<>(currentTours), sorted(newWays), sorted(newPlans));
	}

	private static Set<Long> changed(Map<Long, String> before, Map<Long, String> now) {
		return before.entrySet().stream().filter(line -> !line.getValue().equals(now.get(line.getKey()))).map(Map.Entry::getKey).collect(Collectors.toSet());
	}

	private static List<Related> keep(List<Related> lines, Set<Long> gone, Set<Long> goneRides, Set<Long> goneTours) {
		return new ArrayList<>(lines.stream().filter(line -> !gone.contains(line.id)).map(line -> line.without(goneRides, goneTours)).toList());
	}

	private static List<Related> sorted(List<Related> lines) {
		return lines.stream().map(Related::sorted).sorted(Comparator.comparingLong(Related::id)).toList();
	}

	private static void addRide(long id, Set<Long> known, List<Related> ways, List<Related> plans,
								LongFunction<ComparableLine> rideLines, LongFunction<ComparableLine> tourLines) {
		ComparableLine ride = rideLines.apply(id);
		known.add(id);
		boolean hasWay = false;
		for (Related way : ways) {
			ComparableLine other = rideLines.apply(way.id);
			if (ride.covers(other)) {
				way.covering.add(id);
				if (!hasWay && other.covers(ride)) {
					way.rides.add(id);
					hasWay = true;
				}
			}
		}
		if (!hasWay) {
			List<Long> covering = known.stream().filter(other -> rideLines.apply(other).covers(ride)).toList();
			ways.add(new Related(id, chooseColor(ride, ways, rideLines), new ArrayList<>(List.of(id)), new ArrayList<>(covering), new ArrayList<>()));
		}
		for (Related plan : plans) {
			ComparableLine tour = tourLines.apply(plan.id);
			if (ride.covers(tour)) {
				plan.covering.add(id);
				if (tour.covers(ride)) {
					plan.rides.add(id);
				}
			}
		}
	}

	private static void addTour(long id, Set<Long> rides, List<Related> plans,
								LongFunction<ComparableLine> rideLines, LongFunction<ComparableLine> tourLines) {
		ComparableLine tour = tourLines.apply(id);
		List<Long> covering = rides.stream().filter(ride -> rideLines.apply(ride).covers(tour)).toList();
		List<Long> along = covering.stream().filter(ride -> tour.covers(rideLines.apply(ride))).toList();
		List<Related> same = plans.stream().filter(plan -> tourLines.apply(plan.id).isSameWay(tour)).toList();
		// several plans of the same tour share a color
		int color = same.isEmpty() ? chooseColor(tour, plans, tourLines) : same.getFirst().color;
		same.forEach(plan -> plan.plans.add(id));
		plans.add(new Related(id, color, new ArrayList<>(along), new ArrayList<>(covering), new ArrayList<>(same.stream().map(Related::id).toList())));
	}

	/** Lines sharing a road differ if possible. */
	private static int chooseColor(ComparableLine line, List<Related> others, LongFunction<ComparableLine> lines) {
		double[] shared = new double[COLORS];
		int[] used = new int[COLORS];
		for (Related other : others) {
			shared[other.color] += lines.apply(other.id).share(line);
			used[other.color]++;
		}
		return IntStream.range(0, COLORS).boxed()
			.min(Comparator.<Integer>comparingDouble(color -> shared[color]).thenComparing(color -> used[color]))
			.orElseThrow();
	}
}
