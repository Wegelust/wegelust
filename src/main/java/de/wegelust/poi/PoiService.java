package de.wegelust.poi;

import de.wegelust.WegelustProperties;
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

	/** Shortens the query. Compensated by a larger search radius. */
	private static final int SIMPLIFY_TOLERANCE = 20;

	private final PoiProvider provider;
	private final double privacyTrimMeters;

	PoiService(PoiProvider provider, WegelustProperties properties) {
		this.provider = provider;
		this.privacyTrimMeters = properties.overpass().privacyTrimMeters();
	}

	public Result findAlong(List<Coordinate> route, Set<PoiType> types, int maxDistanceMeters, int maxGapMeters) {
		double[] distances = Geo.cumulativeDistances(route);
		List<Coordinate> searchLine = searchLine(route);
		if (searchLine.size() < 2) {
			return new Result(List.of(), List.of(), true);
		}
		List<Poi> pois = provider.findNear(searchLine, categories(types), maxDistanceMeters + SIMPLIFY_TOLERANCE).stream()
			.filter(place -> types.contains(place.type()))
			.map(place -> new Located(place, Geo.project(place.position(), route, distances)))
			// the edge of an area may be close enough even if its center is not
			.filter(located -> located.projection().distance() - located.place().radius() <= maxDistanceMeters)
			.map(Located::toPoi)
			.sorted(Comparator.comparingDouble(Poi::distanceFromStart))
			.toList();
		return new Result(pois, gaps(pois, distances[distances.length - 1], maxGapMeters), false);
	}

	/**
	 * Requests the places near all these routes at once. Afterwards each of them can be searched without another request.
	 * All of them have to start at the same place.
	 */
	public void prepare(List<List<Coordinate>> routes, Set<PoiType> types, int maxDistanceMeters) {
		List<Coordinate> points = routes.stream().flatMap(route -> searchLine(route).stream()).toList();
		if (points.size() > 1) {
			provider.findNear(points, categories(types), maxDistanceMeters + SIMPLIFY_TOLERANCE);
		}
	}

	/** Requests the places near all these parts at once. Afterwards each of them can be searched without another request. */
	public void prepareParts(List<RoutePart> parts, Set<PoiType> types, int maxDistanceMeters) {
		provider.prepare(parts.stream().map(this::publicLine).filter(line -> !line.isEmpty()).toList(), categories(types),
			maxDistanceMeters);
	}

	/** Places near a part of a route, sorted by their distance from the start of the whole route. */
	public List<Poi> findNear(RoutePart part, Set<PoiType> types, int maxDistanceMeters) {
		List<Coordinate> line = publicLine(part);
		if (line.isEmpty()) {
			return List.of();
		}
		double offset = part.distances()[firstFrom(part.distances(), Math.max(part.fromMeters(), privacyTrimMeters))];
		double[] distances = Geo.cumulativeDistances(line);
		return provider.findNear(line, categories(types), maxDistanceMeters).stream()
			.filter(place -> types.contains(place.type()))
			.map(place -> new Located(place, Geo.project(place.position(), line, distances)))
			.filter(located -> located.projection().distance() - located.place().radius() <= maxDistanceMeters)
			.map(located -> located.toPoi(offset))
			.sorted(Comparator.comparingDouble(Poi::distanceFromStart))
			.toList();
	}

	/** Without what is close to the start or end of the route. Empty if nothing else is left. */
	private List<Coordinate> publicLine(RoutePart part) {
		double[] distances = part.distances();
		double from = Math.max(part.fromMeters(), privacyTrimMeters);
		double to = Math.min(part.toMeters(), distances[distances.length - 1] - privacyTrimMeters);
		int start = firstFrom(distances, from);
		int end = firstFrom(distances, Math.nextUp(to));
		return end - start < 2 ? List.of() : part.route().subList(start, end);
	}

	private static int firstFrom(double[] distances, double meters) {
		int index = 0;
		while (index < distances.length && distances[index] < meters) {
			index++;
		}
		return index;
	}

	private List<Coordinate> searchLine(List<Coordinate> route) {
		return Geo.simplify(Geo.trim(route, privacyTrimMeters), SIMPLIFY_TOLERANCE);
	}

	private static Set<PoiType.Category> categories(Set<PoiType> types) {
		return types.stream().map(PoiType::category).collect(Collectors.toSet());
	}

	private record Located(PoiProvider.Place place, Geo.Projection projection) {

		Poi toPoi() {
			return toPoi(0);
		}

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

	/** A part of the route without any POI, in meters from the start. */
	public record Gap(double from, double to) {
	}

	/** @param tooShort the route is too short to search without revealing its start and end */
	public record Result(List<Poi> pois, List<Gap> gaps, boolean tooShort) {
	}
}
