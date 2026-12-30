package de.wegelust.routing;

/** The kind of bike a tour is planned for or was ridden with. */
public enum Bike {
	ROAD,
	GRAVEL,
	/** Only for tours from Komoot so far, like the next one. There are no profiles to plan with them. */
	MTB,
	TOURING
}
