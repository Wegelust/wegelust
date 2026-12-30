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
		List<RecordingSummary> rides = recent.size() < FEW_RIDES ? all : recent;
		if (rides.size() < FEW_RIDES) {
			return new RiderTitle("Frisch verliebte Wegeseele", "Deine ersten Fahrten sind da. Mit jeder weiteren lernt Wegelust dich besser kennen.");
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
		String where = share < MOSTLY ? "Auf vielen Untergründen zu Hause" : Math.round(share * 100) + " % deiner Kilometer " + switch (bike) {
			case ROAD -> "auf dem Rennrad";
			case GRAVEL -> "auf dem Gravelbike";
			case MTB -> "auf dem Mountainbike";
			case TOURING -> "auf dem Tourenrad";
		};
		return new RiderTitle(trait.adjective + " " + soul, where + ", " + trait.reason + ".");
	}

	private static double distance(List<RecordingSummary> rides, Bike bike) {
		return rides.stream().filter(ride -> ride.bike() == bike).mapToDouble(RecordingSummary::distanceMeters).sum();
	}

	private static Trait trait(double distance, double ascent, double newMeters) {
		double ascentPerKilometer = distance == 0 ? 0 : ascent / distance * 1000;
		double news = distance == 0 ? 0 : newMeters / distance;
		if (ascentPerKilometer >= HILLY) {
			return new Trait("Bergverliebte", "am liebsten bergauf");
		}
		if (news >= CURIOUS) {
			return new Trait("Neugierige", "am liebsten auf neuen Wegen");
		}
		if (ascentPerKilometer < FLAT) {
			return new Trait("Windverliebte", "am liebsten im Flachen");
		}
		if (news <= LOYAL) {
			return new Trait("Heimatverliebte", "am liebsten auf vertrauten Wegen");
		}
		return new Trait("Vergnügte", "mal vertraut und mal neu");
	}

	private record Trait(String adjective, String reason) {
	}
}
