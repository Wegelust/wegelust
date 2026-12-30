package de.wegelust.routing;

public enum BikeProfile {
	/** Paved ways, avoids roads with traffic. */
	ROAD_QUIET(Bike.ROAD),
	/** Paved ways, prefers direct main roads. */
	ROAD_FAST(Bike.ROAD),
	/** Prefers unpaved ways, even if that is longer and hillier. */
	GRAVEL_UNPAVED(Bike.GRAVEL),
	/** Direct ways for a gravel bike, paved or not. */
	GRAVEL_FAST(Bike.GRAVEL),
	/** Up on tracks and down on trails, like the next ones. This one uses trails up to S1. */
	MTB_EASY(Bike.MTB),
	/** Trails up to S2. */
	MTB_MEDIUM(Bike.MTB),
	/** Trails up to S3. */
	MTB_HARD(Bike.MTB),
	/** Every trail, even where cycling is forbidden. Only to find out where somebody has ridden, not to plan with it. */
	MTB_ANY(Bike.MTB);

	private final Bike bike;

	BikeProfile(Bike bike) {
		this.bike = bike;
	}

	/** To follow a line with a bike. Looking for unpaved ways would need more waypoints to stay on it. */
	public static BikeProfile toFollow(Bike bike) {
		return switch (bike) {
			case ROAD -> ROAD_QUIET;
			case MTB -> MTB_HARD;
			case GRAVEL, TOURING -> GRAVEL_FAST;
		};
	}

	/** To find the ways of a line that nobody continues to plan. */
	public static BikeProfile toMatch(Bike bike) {
		return bike == Bike.MTB ? MTB_ANY : toFollow(bike);
	}

	public Bike bike() {
		return bike;
	}
}
