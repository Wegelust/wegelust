package de.wegelust.poi;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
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

	private final PoiProvider provider;
	private final PoiCoverage coverage;

	PoiService(PoiProvider provider, PoiCoverage coverage) {
		this.provider = provider;
		this.coverage = coverage;
	}

	public Result findAlong(List<Coordinate> route, Set<PoiType> types, int maxDistanceMeters, int maxGapMeters) {
		if (route.size() < 2) {
			return new Result(List.of(), List.of(), List.of());
		}
		double[] distances = Geo.cumulativeDistances(route);
		List<Poi> pois = findNear(new RoutePart(route, distances, 0, distances[distances.length - 1]), types, maxDistanceMeters);
		return new Result(pois, gaps(pois, distances[distances.length - 1], maxGapMeters), uncovered(route, distances));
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
		double[] distances = Geo.cumulativeDistances(line);
		return provider.findNear(line, categories(types), maxDistanceMeters).stream()
			.filter(place -> types.contains(place.type()))
			.map(place -> new Located(place, Geo.project(place.position(), line, distances)))
			// the edge of an area may be close enough even if its center is not
			.filter(located -> located.projection().distance() - located.place().radius() <= maxDistanceMeters)
			.map(located -> located.toPoi(offset))
			.sorted(Comparator.comparingDouble(Poi::distanceFromStart))
			.toList();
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

	private record Located(PoiProvider.Place place, Geo.Projection projection) {

		Poi toPoi(double offset) {
			return new Poi(place.id(), place.type(), place.name(), place.openingHours(), place.website(),
				place.position().lon(), place.position().lat(), place.radius() > 0, projection.distance(),
				offset + projection.along());
		}
	}

	static List<Gap> gaps(List<Poi> sortedPois, double routeLength, int maxGapMeters) {
		List<Gap> gaps = new ArrayList<>();
		double previous = 0;
		for (Poi poi : sortedPois) {
			if (poi.distanceFromStart() - previous > maxGapMeters) {
				gaps.add(new Gap(previous, poi.distanceFromStart()));
			}
			previous = poi.distanceFromStart();
		}
		if (routeLength - previous > maxGapMeters) {
			gaps.add(new Gap(previous, routeLength));
		}
		return gaps;
	}

	/** @param distances from the start for every point of the route */
	public record RoutePart(List<Coordinate> route, double[] distances, double fromMeters, double toMeters) {
	}

	public record Poi(String id, PoiType type, @Nullable String name, @Nullable String openingHours,
					  @Nullable String website, double lon, double lat, boolean area, double distanceToRoute, double distanceFromStart) {

		public Poi at(double newDistanceFromStart) {
			return new Poi(id, type, name, openingHours, website, lon, lat, area, 0, newDistanceFromStart);
		}
	}

	/** A part of the route, in meters from the start. */
	public record Gap(double from, double to) {
	}

	/** @param uncovered parts of the route for which there is no data, so nobody knows whether there are places */
	public record Result(List<Poi> pois, List<Gap> gaps, List<Gap> uncovered) {
	}
}
