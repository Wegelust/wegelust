package de.wegelust.web;

import de.wegelust.recording.RecordingSummary;
import org.jspecify.annotations.Nullable;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** @param month null for rides without a date */
record RideMonth(@Nullable YearMonth month, List<RecordingSummary> rides) {

	/** Keeps the order of the rides. */
	static List<RideMonth> group(List<RecordingSummary> rides, ZoneId zone) {
		Map<YearMonth, List<RecordingSummary>> months = new LinkedHashMap<>();
		for (RecordingSummary ride : rides) {
			YearMonth month = ride.startedAt() == null ? null
				: YearMonth.from(ride.startedAt().atZoneSameInstant(zone));
			months.computeIfAbsent(month, _ -> new ArrayList<>()).add(ride);
		}
		return months.entrySet().stream().map(entry -> new RideMonth(entry.getKey(), entry.getValue())).toList();
	}

	public double distanceMeters() {
		return rides.stream().mapToDouble(RecordingSummary::distanceMeters).sum();
	}

	public double ascentMeters() {
		return rides.stream().mapToDouble(RecordingSummary::ascentMeters).sum();
	}
}
