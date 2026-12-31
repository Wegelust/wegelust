package de.wegelust.geocoding;

/** The part of the map that is visible, where places are more likely to be meant than elsewhere. */
public record Focus(double lon, double lat, double zoom) {

	/** From far away nothing is near, and from very near only the closest houses would be. */
	int photonZoom() {
		return (int) Math.round(Math.clamp(zoom, 9, 14));
	}
}
