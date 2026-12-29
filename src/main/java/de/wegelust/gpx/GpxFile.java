package de.wegelust.gpx;

import java.util.List;

/** @param places waypoints of the file, they belong to all of its tracks */
public record GpxFile(List<GpxTrack> tracks, List<GpxPlace> places) {
}
