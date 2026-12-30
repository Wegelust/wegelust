package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Tile;
import org.springframework.stereotype.Service;

import java.util.List;

/** Finds trails for mountain bikes. */
@Service
public class TrailService {

	private final TrailRepository trails;

	TrailService(TrailRepository trails) {
		this.trails = trails;
	}

	/** The trails around a place that are not more difficult, empty if none are known there. */
	public List<TrailRun> findAround(Coordinate center, double radiusMeters, int maxLevel) {
		return TrailJoiner.join(trails.find(Tile.near(List.of(center), radiusMeters), maxLevel)).stream()
			.filter(run -> Geo.distance(center, run.line().getFirst()) <= radiusMeters
				&& Geo.distance(center, run.line().getLast()) <= radiusMeters)
			.toList();
	}
}
