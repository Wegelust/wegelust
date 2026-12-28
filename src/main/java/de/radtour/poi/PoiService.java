package de.radtour.poi;

import de.radtour.RadtourProperties;
import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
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

	PoiService(PoiProvider provider, RadtourProperties properties) {
		this.provider = provider;
		this.privacyTrimMeters = properties.overpass().privacyTrimMeters();
	}

	public Result findAlong(List<Coordinate> route, Set<PoiType> types, int maxDistanceMeters, int maxGapMeters) {
		double[] distances = Geo.cumulativeDistances(route);
		List<Coordinate> searchLine = Geo.simplify(Geo.trim(route, privacyTrimMeters), SIMPLIFY_TOLERANCE);
		if (searchLine.size() < 2) {
			return new Result(List.of(), List.of(), true);
		}
		Set<PoiType.Category> categories = types.stream().map(PoiType::category).collect(Collectors.toSet());
		List<Poi> pois = provider.findNear(searchLine, categories, maxDistanceMeters + SIMPLIFY_TOLERANCE).stream()
			.filter(place -> types.contains(place.type()))
			.map(place -> toPoi(place, route, distances))
			// for areas only the center is known, their edge may well be close enough
			.filter(poi -> poi.area() || poi.distanceToRoute() <= maxDistanceMeters)
			.sorted(Comparator.comparingDouble(Poi::distanceFromStart))
			.toList();
		return new Result(pois, gaps(pois, distances[distances.length - 1], maxGapMeters), false);
	}

	private static Poi toPoi(PoiProvider.Place place, List<Coordinate> route, double[] distances) {
		Geo.Projection projection = Geo.project(place.position(), route, distances);
		return new Poi(place.id(), place.type(), place.name(), place.openingHours(), place.website(),
			place.position().lon(), place.position().lat(), place.area(), projection.distance(), projection.along());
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

	public record Poi(String id, PoiType type, @Nullable String name, @Nullable String openingHours,
					  @Nullable String website, double lon, double lat, boolean area, double distanceToRoute, double distanceFromStart) {
	}

	/** A part of the route without any POI, in meters from the start. */
	public record Gap(double from, double to) {
	}

	/** @param tooShort the route is too short to search without revealing its start and end */
	public record Result(List<Poi> pois, List<Gap> gaps, boolean tooShort) {
	}
}
