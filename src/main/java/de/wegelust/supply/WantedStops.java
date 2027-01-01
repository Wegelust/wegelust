package de.wegelust.supply;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.poi.PoiPreference;
import de.wegelust.poi.PoiService.Poi;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Chooses the places for the stops that are wanted on a round trip. */
public final class WantedStops {

	/** The round trip is led to places that are this close to it. */
	static final int MAX_DISTANCE_METERS = 500;
	/** How far another place may be from the stop, in case that is closed or not liked. Also how far around the route to look for places. */
	public static final int ALTERNATIVE_METERS = 1000;

	/** Part of the distance by which a stop may be earlier or later than wanted. */
	private static final double TOLERANCE = 0.1;
	private static final double MIN_TOLERANCE_METERS = 2_000;
	private static final double MAX_TOLERANCE_METERS = 10_000;
	/** As bad as being half of the tolerance away from where the stop is wanted. */
	private static final double NO_ALTERNATIVE_COST = 0.5;

	private WantedStops() {
	}

	/**
	 * @param pois     up to {@link #ALTERNATIVE_METERS} from the route
	 * @param distance length of the round trip
	 */
	public static Choice choose(List<Poi> pois, double distance, List<WantedStop> wanted) {
		double tolerance = Math.clamp(TOLERANCE * distance, MIN_TOLERANCE_METERS, MAX_TOLERANCE_METERS);
		Set<String> used = new HashSet<>();
		List<Chosen> chosen = new ArrayList<>();
		List<WantedStop> missing = new ArrayList<>();
		// one that could be anything must not take the only place of another one
		for (WantedStop stop : wanted.stream().sorted(Comparator.comparingInt(stop -> stop.types().size())).toList()) {
			Optional<Poi> best = pois.stream()
				.filter(poi -> stop.types().contains(poi.type()) && !used.contains(poi.id())
					&& poi.distanceToRoute() <= MAX_DISTANCE_METERS && Math.abs(poi.distanceFromStart() - stop.meters()) <= tolerance)
				.min(Comparator.comparingDouble(poi -> Math.abs(poi.distanceFromStart() - stop.meters()) / tolerance
					+ PoiPreference.ratedMeters(poi, poi.distanceToRoute()) / MAX_DISTANCE_METERS
					+ (findAlternative(pois, poi, stop, Set.of()) == null ? NO_ALTERNATIVE_COST : 0)));
			best.ifPresentOrElse(poi -> {
				used.add(poi.id());
				chosen.add(new Chosen(stop, poi));
			}, () -> missing.add(stop));
		}
		chosen.sort(Comparator.comparingDouble(stop -> stop.poi().distanceFromStart()));
		missing.sort(Comparator.comparingInt(WantedStop::meters));
		return new Choice(chosen, missing);
	}

	/** The best other place close to each stop, sorted by their distance from the start. Stops without one nearby have none. */
	public static List<Poi> findAlternatives(List<Poi> pois, Collection<Chosen> stops) {
		Set<String> used = new HashSet<>();
		stops.forEach(stop -> used.add(stop.poi().id()));
		List<Poi> alternatives = new ArrayList<>();
		for (Chosen stop : stops) {
			Poi alternative = findAlternative(pois, stop.poi(), stop.wanted(), used);
			if (alternative != null) {
				used.add(alternative.id());
				alternatives.add(alternative);
			}
		}
		alternatives.sort(Comparator.comparingDouble(Poi::distanceFromStart));
		return alternatives;
	}

	private static @Nullable Poi findAlternative(List<Poi> pois, Poi stop, WantedStop wanted, Set<String> used) {
		return pois.stream()
			.filter(poi -> wanted.types().contains(poi.type()) && !poi.id().equals(stop.id()) && !used.contains(poi.id())
				&& distance(poi, stop) <= ALTERNATIVE_METERS)
			// those who planned to eat something need another place for that
			.min(Comparator.comparing((Poi poi) -> SupplyStops.hasOnlyWater(poi) && !SupplyStops.hasOnlyWater(stop))
				.thenComparingDouble(poi -> PoiPreference.ratedMeters(poi, distance(poi, stop))))
			.orElse(null);
	}

	private static double distance(Poi a, Poi b) {
		return Geo.distance(new Coordinate(a.lon(), a.lat()), new Coordinate(b.lon(), b.lat()));
	}

	/** A place and what it was chosen for. */
	public record Chosen(WantedStop wanted, Poi poi) {
	}

	/**
	 * @param stops   sorted by their distance from the start
	 * @param missing those without any suitable place
	 */
	public record Choice(List<Chosen> stops, List<WantedStop> missing) {
	}
}
