package de.wegelust.departure;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** When the rider is where. Breaks are not known, so they do not count. Each day of a trip starts at the same time. */
public final class Arrivals {

	private final LocalDateTime departure;
	private final ZoneId zone;
	private final double metersPerSecond;
	private final List<RideDay> days;

	private Arrivals(LocalDateTime departure, ZoneId zone, double metersPerSecond, List<RideDay> days) {
		this.departure = departure;
		this.zone = zone;
		this.metersPerSecond = metersPerSecond;
		this.days = days;
	}

	/**
	 * @param kilometersPerHour average speed, including climbs
	 * @param length            of the whole route in meters
	 * @param days              empty if everything is ridden on one day
	 * @throws IllegalArgumentException if the days do not follow each other
	 */
	public static Arrivals of(LocalDateTime departure, ZoneId zone, double kilometersPerHour, double length, List<RideDay> days) {
		List<RideDay> complete = new ArrayList<>();
		int number = 0;
		double from = 0;
		for (int i = 0; i < days.size(); i++) {
			RideDay day = days.get(i);
			if (day.number() <= number || !(day.toMeters() >= from)) {
				throw new IllegalArgumentException("The days do not follow each other");
			}
			// the browser may round the length differently
			double to = i == days.size() - 1 ? length : Math.min(day.toMeters(), length);
			complete.add(new RideDay(day.number(), from, to));
			number = day.number();
			from = to;
		}
		return new Arrivals(departure, zone, kilometersPerHour / 3.6,
			complete.isEmpty() ? List.of(new RideDay(1, 0, length)) : List.copyOf(complete));
	}

	public List<RideDay> days() {
		return days;
	}

	/** Where a night is, that is the evening and not the next morning. */
	public ZonedDateTime at(double meters) {
		return at(dayAt(meters), meters);
	}

	/** On the given day, which also tells whether the end of one or the start of the next one is meant. */
	public ZonedDateTime at(RideDay day, double meters) {
		double ridden = Math.clamp(meters, day.fromMeters(), day.toMeters()) - day.fromMeters();
		return start(day).plus(Duration.ofSeconds(Math.round(ridden / metersPerSecond)));
	}

	/** At the same time of the day also after the clocks have been changed. */
	public ZonedDateTime start(RideDay day) {
		return departure.plusDays(day.number() - 1L).atZone(zone);
	}

	/** A meter more, because the browser may have rounded. */
	public RideDay dayAt(double meters) {
		return days.stream().filter(day -> meters <= day.toMeters() + 1).findFirst().orElse(days.getLast());
	}
}
