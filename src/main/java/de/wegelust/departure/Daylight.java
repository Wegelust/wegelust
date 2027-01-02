package de.wegelust.departure;

import de.wegelust.geo.Coordinate;
import org.shredzone.commons.suncalc.SunPosition;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** How light it is during a ride. Calculated here, so it is known for every day. */
public final class Daylight {

	/** In degrees, when the upper edge of the sun disappears. */
	private static final double SUNSET = -0.833;
	private static final double END_OF_TWILIGHT = -6;

	private Daylight() {
	}

	public static Light at(Coordinate place, ZonedDateTime time) {
		double altitude = SunPosition.compute().on(time).at(place.lat(), place.lon()).execute().getTrueAltitude();
		return altitude > SUNSET ? Light.DAY : altitude > END_OF_TWILIGHT ? Light.DUSK : Light.DARK;
	}

	/** Every sunrise and sunset on the way, not those during the nights of a trip. */
	public static List<Change> changes(List<RideSection> sections, Arrivals arrivals) {
		List<Change> changes = new ArrayList<>();
		for (int i = 1; i < sections.size(); i++) {
			RideSection before = sections.get(i - 1);
			RideSection after = sections.get(i);
			if (!before.day().equals(after.day())) {
				continue;
			}
			boolean wasDay = isDay(before.place(), before.middle());
			if (wasDay != isDay(after.place(), after.middle())) {
				changes.add(between(before, after, wasDay, arrivals));
			}
		}
		return changes;
	}

	private static Change between(RideSection before, RideSection after, boolean wasDay, Arrivals arrivals) {
		double low = (before.fromMeters() + before.toMeters()) / 2;
		double high = (after.fromMeters() + after.toMeters()) / 2;
		// both are so close to each other that the place does not matter
		while (high - low > 10) {
			double middle = (low + high) / 2;
			if (isDay(before.place(), arrivals.at(before.day(), middle)) == wasDay) {
				low = middle;
			} else {
				high = middle;
			}
		}
		return new Change(before.day(), !wasDay, high, arrivals.at(before.day(), high));
	}

	private static boolean isDay(Coordinate place, ZonedDateTime time) {
		return at(place, time) == Light.DAY;
	}

	public enum Light {
		DAY, DUSK, DARK
	}

	/** @param sunrise otherwise it is the sunset */
	public record Change(RideDay day, boolean sunrise, double meters, ZonedDateTime time) {
	}
}
