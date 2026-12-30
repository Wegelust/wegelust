package de.wegelust.achievement;

import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Tells kindly how somebody rides, not how good they are. It fits to everybody regardless of their gender.
 *
 * @param reason why it is this one, otherwise it would sound like a horoscope
 */
public record RiderTitle(String name, String reason) {

	private static final int FEW_RIDES = 10;
	private static final double MOSTLY = 0.65;
	/** Meters of ascent per kilometer. */
	private static final double HILLY = 8;
	private static final double FLAT = 3;
	/** Part of the distance on ways that were new. */
	private static final double CURIOUS = 0.6;
	private static final double LOYAL = 0.25;

	/**
	 * Those of the last year count, or all if these are only a few.
	 *
	 * @param newMeters by the id of the ride, length of the ways that were new
	 */
	static RiderTitle of(List<RecordingSummary> all, Map<Long, Double> newMeters, OffsetDateTime now) {
		OffsetDateTime yearAgo = now.minusYears(1);
		List<RecordingSummary> recent = all.stream().filter(ride -> ride.startedAt() != null && ride.startedAt().isAfter(yearAgo)).toList();
		boolean lastYear = recent.size() >= FEW_RIDES;
		List<RecordingSummary> rides = lastYear ? recent : all;
		if (rides.size() < FEW_RIDES) {
			return new RiderTitle("Frisch verliebte Wegeseele", "Du und dein Rad: Das ist erst der Anfang.");
		}
		double distance = rides.stream().mapToDouble(RecordingSummary::distanceMeters).sum();
		double ascent = rides.stream().mapToDouble(RecordingSummary::ascentMeters).sum();
		double news = rides.stream().mapToDouble(ride -> newMeters.getOrDefault(ride.id(), 0.0)).sum();
		Bike bike = Arrays.stream(Bike.values()).max(Comparator.comparingDouble(value -> distance(rides, value))).orElseThrow();
		double share = distance == 0 ? 0 : distance(rides, bike) / distance;
		Trait trait = trait(distance, ascent, news);
		String soul = share < MOSTLY ? "Wegeseele" : switch (bike) {
			case ROAD -> "Asphaltseele";
			case GRAVEL -> "Schotterseele";
			case MTB -> "Waldseele";
			case TOURING -> "Reiseseele";
		};
		String bikes = share < MOSTLY ? "deine Räder" : switch (bike) {
			case ROAD -> "dein Rennrad";
			case GRAVEL -> "dein Gravelbike";
			case MTB -> "dein Mountainbike";
			case TOURING -> "dein Tourenrad";
		};
		return new RiderTitle(trait.adjective + " " + soul,
			"Du und " + bikes + ": " + (lastYear ? "ein Jahr voller " + trait.yearFullOf : trait.soMuch) + ".");
	}

	private static double distance(List<RecordingSummary> rides, Bike bike) {
		return rides.stream().filter(ride -> ride.bike() == bike).mapToDouble(RecordingSummary::distanceMeters).sum();
	}

	private static Trait trait(double distance, double ascent, double newMeters) {
		double ascentPerKilometer = distance == 0 ? 0 : ascent / distance * 1000;
		double news = distance == 0 ? 0 : newMeters / distance;
		if (ascentPerKilometer >= HILLY) {
			return new Trait("Bergverliebte", "Berge", "so viele Berge");
		}
		if (news >= CURIOUS) {
			return new Trait("Neugierige", "neuer Wege", "so viele neue Wege");
		}
		if (ascentPerKilometer < FLAT) {
			return new Trait("Windverliebte", "Weite", "so viel Weite");
		}
		if (news <= LOYAL) {
			return new Trait("Heimatverliebte", "Lieblingsrunden", "so viele Lieblingsrunden");
		}
		return new Trait("Vergnügte", "Abwechslung", "so viel Abwechslung");
	}

	/** @param soMuch if the rides are from more than a year */
	private record Trait(String adjective, String yearFullOf, String soMuch) {
	}
}
