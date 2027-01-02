package de.wegelust.poi;

import de.wegelust.geo.Area;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.LineIndex;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class PoiService {

	/** Distance between the positions for which is checked whether there is any data. */
	private static final double COVERAGE_STEP = 500;
	/** The same for an area, in each direction. */
	private static final int COVERAGE_POINTS = 5;
	/** More places in an area would only slow down the map. */
	private static final int MAX_IN_AREA = 1000;
	/** So many of them are worth a list. */
	private static final int LISTED_IN_AREA = 8;
	/** Supplies farther away from the route are not worth a detour. */
	private static final int MAX_SUPPLY_METERS = 500;

	private final PoiProvider provider;
	private final PoiCoverage coverage;

	PoiService(PoiProvider provider, PoiCoverage coverage) {
		this.provider = provider;
		this.coverage = coverage;
	}

	/** Supplies that are close enough to the route to stop there. */
	public SupplyResult findSupplies(List<Coordinate> route, Set<PoiType> types) {
		if (!categories(types).equals(Set.of(PoiType.Category.SUPPLY))) {
			throw new IllegalArgumentException("There are no such supplies");
		}
		Result result = findAlong(route, types, MAX_SUPPLY_METERS);
		return new SupplyResult(result.pois(), result.uncovered(), MAX_SUPPLY_METERS);
	}

	public Result findAlong(List<Coordinate> route, Set<PoiType> types, int maxDistanceMeters) {
		if (route.size() < 2) {
			return new Result(List.of(), List.of());
		}
		double[] distances = Geo.cumulativeDistances(route);
		List<Poi> pois = findNear(new RoutePart(route, distances, 0, distances[distances.length - 1]), types, maxDistanceMeters);
		return new Result(pois, uncovered(route, distances));
	}

	/** Places near a part of a route, sorted by their distance from the start of the whole route. */
	public List<Poi> findNear(RoutePart part, Set<PoiType> types, int maxDistanceMeters) {
		int start = firstFrom(part.distances(), part.fromMeters());
		int end = firstFrom(part.distances(), Math.nextUp(part.toMeters()));
		if (end - start < 2) {
			return List.of();
		}
		List<Coordinate> line = part.route().subList(start, end);
		double offset = part.distances()[start];
		LineIndex index = new LineIndex(line, Geo.cumulativeDistances(line));
		return provider.findNear(line, categories(types), maxDistanceMeters).stream()
			.filter(place -> types.contains(place.type()))
			.<Poi>mapMulti((place, found) -> {
				// the edge of an area may be close enough even if its center is not
				Geo.Projection projection = index.project(place.position(), maxDistanceMeters + place.radius());
				if (projection != null) {
					found.accept(toPoi(place, projection, offset));
				}
			})
			.sorted(Comparator.comparingDouble(Poi::distanceFromStart))
			.toList();
	}

	/** Places in an area, the best ones first. If there are too many, only those that suit cyclists and those closest to the center. */
	public AreaResult findIn(Area area, Set<PoiType> types, Coordinate center) {
		List<PoiProvider.Place> places = provider.findIn(area, types, center, MAX_IN_AREA + 1);
		List<AreaPoi> pois = places.stream().limit(MAX_IN_AREA)
			.sorted(PoiPreference.bikeFriendlyFirst(place -> Geo.distance(place.position(), center)))
			.map(place -> new AreaPoi(place.id(), place.type(), place.name(), place.openingHours(), place.website(),
				place.bikeFriendly(), place.tents(),
				place.position().lon(), place.position().lat(), place.radius() > 0))
			.toList();
		return new AreaResult(pois, Math.min(pois.size(), LISTED_IN_AREA), places.size() > MAX_IN_AREA, coverage(area));
	}

	private Coverage coverage(Area area) {
		int covered = 0;
		for (int x = 0; x < COVERAGE_POINTS; x++) {
			for (int y = 0; y < COVERAGE_POINTS; y++) {
				double lon = area.west() + (area.east() - area.west()) * (x + 0.5) / COVERAGE_POINTS;
				double lat = area.south() + (area.north() - area.south()) * (y + 0.5) / COVERAGE_POINTS;
				if (coverage.covers(new Coordinate(lon, lat))) {
					covered++;
				}
			}
		}
		return covered == 0 ? Coverage.NONE : covered == COVERAGE_POINTS * COVERAGE_POINTS ? Coverage.ALL : Coverage.PART;
	}

	/** Whether there is data about places everywhere along the line. */
	public boolean covers(List<Coordinate> line) {
		return uncovered(line, Geo.cumulativeDistances(line)).isEmpty();
	}

	/** The parts of the route without any data about places. */
	private List<Gap> uncovered(List<Coordinate> route, double[] distances) {
		List<Gap> parts = new ArrayList<>();
		double checked = Double.NEGATIVE_INFINITY;
		double from = -1;
		for (int i = 0; i < route.size(); i++) {
			boolean last = i == route.size() - 1;
			if (distances[i] - checked < COVERAGE_STEP && !last) {
				continue;
			}
			checked = distances[i];
			if (coverage.covers(route.get(i))) {
				if (from >= 0) {
					parts.add(new Gap(from, distances[i]));
					from = -1;
				}
			} else if (from < 0) {
				from = distances[i];
			}
		}
		if (from >= 0) {
			parts.add(new Gap(from, distances[distances.length - 1]));
		}
		return parts;
	}

	private static int firstFrom(double[] distances, double meters) {
		int index = 0;
		while (index < distances.length && distances[index] < meters) {
			index++;
		}
		return index;
	}

	private static Set<PoiType.Category> categories(Set<PoiType> types) {
		return types.stream().map(PoiType::category).collect(Collectors.toSet());
	}

	private static Poi toPoi(PoiProvider.Place place, Geo.Projection projection, double offset) {
		return new Poi(place.id(), place.type(), place.name(), place.openingHours(), place.website(),
			place.bikeFriendly(), place.tents(),
			place.position().lon(), place.position().lat(), place.radius() > 0, projection.distance(),
			offset + projection.along());
	}

	/** @param distances from the start for every point of the route */
	public record RoutePart(List<Coordinate> route, double[] distances, double fromMeters, double toMeters) {
	}

	public record Poi(String id, PoiType type, @Nullable String name, @Nullable String openingHours,
					  @Nullable String website, boolean bikeFriendly, boolean tents, double lon, double lat, boolean area, double distanceToRoute,
					  double distanceFromStart) implements PoiPreference.Preferable {

		public Poi at(double newDistanceFromStart) {
			return new Poi(id, type, name, openingHours, website, bikeFriendly, tents, lon, lat, area, 0, newDistanceFromStart);
		}
	}

	/** A place that was found without a route. */
	public record AreaPoi(String id, PoiType type, @Nullable String name, @Nullable String openingHours,
						  @Nullable String website, boolean bikeFriendly, boolean tents, double lon, double lat, boolean area) {
	}

	/** For how much of an area there is data. */
	public enum Coverage {
		ALL, PART, NONE
	}

	/**
	 * @param pois   the best ones first
	 * @param listed how many of them are worth a list
	 * @param more   whether there are more places than these
	 */
	public record AreaResult(List<AreaPoi> pois, int listed, boolean more, Coverage coverage) {
	}

	/** A part of the route, in meters from the start. */
	public record Gap(double from, double to) {
	}

	/** @param maxDistanceMeters how far away from the route was searched */
	public record SupplyResult(List<Poi> pois, List<Gap> uncovered, int maxDistanceMeters) {
	}

	/** @param uncovered parts of the route for which there is no data, so nobody knows whether there are places */
	public record Result(List<Poi> pois, List<Gap> uncovered) {
	}
}
