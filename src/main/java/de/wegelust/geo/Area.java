package de.wegelust.geo;

/** A part of the map between two meridians and two parallels. It can not cross the 180th meridian. */
public record Area(double west, double south, double east, double north) {

	public Area {
		if (!Coordinate.isValid(west, south) || !Coordinate.isValid(east, north) || west > east || south > north) {
			throw new IllegalArgumentException("Invalid area");
		}
	}
}
