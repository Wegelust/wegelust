package de.radtour.routing;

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

	public Bike bike() {
		return bike;
	}

	/** The profile for the same bike with the most direct ways. */
	public BikeProfile fastest() {
		return switch (bike) {
			case ROAD -> ROAD_FAST;
			case GRAVEL -> GRAVEL_FAST;
		};
	}
}
