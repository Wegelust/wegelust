package de.wegelust.web;

import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import org.jspecify.annotations.Nullable;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * @param month null for rides without a date
 * @param ways  the rides, those along the same way together
 */
record RideMonth(@Nullable YearMonth month, List<Way> ways) {

	/**
	 * Keeps the order of the rides. Several ones along the same way are where the first of them is.
	 *
	 * @param sameWays the ids of rides along the same way. A ride that is missing is on its own
	 */
	static List<RideMonth> group(List<RecordingSummary> rides, Collection<List<Long>> sameWays, ZoneId zone) {
		Map<Long, Long> wayByRide = new LinkedHashMap<>();
		sameWays.forEach(way -> way.forEach(id -> wayByRide.put(id, way.getFirst())));
		Map<YearMonth, Map<Long, List<RecordingSummary>>> months = new LinkedHashMap<>();
		for (RecordingSummary ride : rides) {
			YearMonth month = ride.startedAt() == null ? null
				: YearMonth.from(ride.startedAt().atZoneSameInstant(zone));
			months.computeIfAbsent(month, _ -> new LinkedHashMap<>())
				.computeIfAbsent(wayByRide.getOrDefault(ride.id(), ride.id()), _ -> new ArrayList<>()).add(ride);
		}
		return months.entrySet().stream()
			.map(entry -> new RideMonth(entry.getKey(), entry.getValue().values().stream().map(Way::new).toList()))
			.toList();
	}

	/** The newest one comes first. */
	static List<Integer> years(List<RideMonth> months) {
		return months.stream().map(RideMonth::month).filter(Objects::nonNull).map(YearMonth::getYear).distinct().toList();
	}

	static List<Bike> bikes(Collection<Bike> used) {
		return used.stream().distinct().sorted().toList();
	}

	public List<RecordingSummary> rides() {
		return ways.stream().flatMap(way -> way.rides.stream()).toList();
	}

	public double distanceMeters() {
		return rides().stream().mapToDouble(RecordingSummary::distanceMeters).sum();
	}

	public double ascentMeters() {
		return rides().stream().mapToDouble(RecordingSummary::ascentMeters).sum();
	}

	record Way(List<RecordingSummary> rides) {

		/** The one that is used most, of several ones the newest. */
		public String name() {
			Map<String, Integer> counts = new LinkedHashMap<>();
			rides.forEach(ride -> counts.merge(ride.name(), 1, Integer::sum));
			int most = counts.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
			return counts.entrySet().stream().filter(name -> name.getValue() == most).findFirst().orElseThrow().getKey();
		}

		/** They differ a little, because of detours. */
		public double averageMeters() {
			return rides.stream().mapToDouble(RecordingSummary::distanceMeters).average().orElseThrow();
		}
	}
}
