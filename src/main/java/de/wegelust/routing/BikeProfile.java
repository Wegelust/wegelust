package de.wegelust.routing;

public enum BikeProfile {
	/** Paved ways, avoids roads with traffic. */
	ROAD_QUIET(Bike.ROAD),
	/** Paved ways, prefers direct main roads. */
	ROAD_FAST(Bike.ROAD),
	/** Prefers unpaved ways, even if that is longer and hillier. */
	GRAVEL_UNPAVED(Bike.GRAVEL),
	/** Direct ways for a gravel bike, paved or not. */
	GRAVEL_FAST(Bike.GRAVEL);

	private final Bike bike;

	BikeProfile(Bike bike) {
		this.bike = bike;
	}

	/** To follow a line with a bike. Looking for unpaved ways would need more waypoints to stay on it. */
	public static BikeProfile toFollow(Bike bike) {
		return bike == Bike.ROAD ? ROAD_QUIET : GRAVEL_FAST;
	}

	public Bike bike() {
		return bike;
	}
}
