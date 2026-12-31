package de.wegelust.suggestion;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.heatmap.HeatmapService;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.poi.PoiException;
import de.wegelust.poi.PoiService;
import de.wegelust.routing.Bike;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import de.wegelust.search.Search;
import de.wegelust.search.SearchStep;
import de.wegelust.supply.Supply;
import de.wegelust.supply.SupplyStops;
import de.wegelust.trail.TrailCoverage;
import de.wegelust.trail.TrailRun;
import de.wegelust.trail.TrailService;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;

/** Suggests round trips. */
@Service
public class SuggestionService {

	private static final Logger LOG = LoggerFactory.getLogger(SuggestionService.class);

	private static final int MAX_SUGGESTIONS = 6;
	private static final double HALFWAY_COST = 0.5;
	private static final double NOT_CHECKED_COST = 0.5;
	/** If none of the supplies has an alternative. */
	private static final double NO_ALTERNATIVES_COST = 0.1;

	private final RouteService routes;
	private final HeatmapService heatmap;
	private final PoiService pois;
	private final TrailService trails;
	private final TrailCoverage coverage;
	private final WegelustProperties properties;

	SuggestionService(RouteService routes, HeatmapService heatmap, PoiService pois, TrailService trails, TrailCoverage coverage,
					  WegelustProperties properties) {
		this.routes = routes;
		this.heatmap = heatmap;
		this.pois = pois;
		this.trails = trails;
		this.coverage = coverage;
		this.properties = properties;
	}

	/** Roughly, because it depends on what is found. */
	public Duration expectedDuration(Criteria criteria) {
		Duration search = properties.suggestions().timeBudgetFor(criteria.distance().value());
		return criteria.supply() == null ? search : search.plus(properties.suggestions().supplyBudget().dividedBy(2));
	}

	/** @throws CancellationException if the search has been stopped */
	public Result suggest(long userId, Criteria criteria, Search search) {
		search.report(SearchStep.ROUND_TRIPS, 0);
		LoopSearch loops = new LoopSearch(routes, heatmap.riddenWays(userId), criteria, findTrails(criteria), MAX_SUGGESTIONS,
			properties.suggestions().maxCandidates(), candidate -> estimateSupplyCost(candidate, criteria), search::isStopped, RandomGenerator.getDefault());
		// each round trip consists of several legs, two at a time are enough to keep all threads busy
		int parallelism = Math.min(2, properties.brouter().searchParallelism());
		long startedAt = System.nanoTime();
		LoopSearch.Result found = loops.run(
			properties.suggestions().timeBudgetFor(criteria.distance().value()), properties.suggestions().maxTimeBudget(), parallelism);
		LOG.info("Calculated {} round trips in {} ms", found.calculated(),
			Duration.ofNanos(System.nanoTime() - startedAt).toMillis());

		search.checkStopped();
		search.report(SearchStep.SUPPLIES, 0);
		Supply wanted = criteria.supply();
		SupplySearch supplies = wanted == null ? new SupplySearch(List.of(), null)
			: findSupplies(found.best(), criteria, search::isStopped);
		RiddenWays ridden = heatmap.riddenWays(userId);
		List<Rated> rated = new ArrayList<>();
		for (int i = 0; i < found.best().size(); i++) {
			Supplied supplied = i < supplies.results().size() ? supplies.results().get(i) : null;
			rated.add(rate(found.best().get(i), criteria, supplied, ridden));
		}
		return new Result(found.calculated(), rated.stream()
			.sorted(Comparator.comparing(Rated::fits).reversed().thenComparingDouble(Rated::cost))
			.map(Rated::suggestion)
			.toList(), supplies.problem(),
			wanted == null || found.best().stream().allMatch(candidate -> pois.covers(candidate.coordinates())),
			found.withTrails() ? null : explainMissingTrails(criteria));
	}

	private @Nullable MissingTrails explainMissingTrails(Criteria criteria) {
		if (criteria.profile().bike() != Bike.MTB) {
			return null;
		}
		return switch (coverage.at(criteria.start())) {
			case KNOWN -> MissingTrails.NONE_NEARBY;
			case IMPORTING -> MissingTrails.IMPORTING;
			case MISSING -> MissingTrails.NO_DATA;
		};
	}

	private List<TrailRun> findTrails(Criteria criteria) {
		return criteria.profile().bike() != Bike.MTB ? List.of()
			: trails.findAround(criteria.start(), TrailLoops.reach(criteria), Trails.maxLevel(criteria.profile()));
	}

	/** Elements of the result are null if their search failed or did not finish in time. */
	private SupplySearch findSupplies(List<Candidate> candidates, Criteria criteria, BooleanSupplier cancelled) {
		Supply supply = criteria.supply();
		AtomicReferenceArray<@Nullable Supplied> results = new AtomicReferenceArray<>(candidates.size());
		AtomicReference<@Nullable String> problem = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);
		Thread worker = Thread.ofVirtual().name("supply-search").start(() -> {
			try {
				for (int i = 0; i < candidates.size() && !Thread.currentThread().isInterrupted() && !cancelled.getAsBoolean(); i++) {
					results.set(i, addSupplies(candidates.get(i), criteria));
				}
			} catch (PoiException e) {
				LOG.info("Could not search supplies for the suggestions: {}", e.getMessage());
				problem.set(e.getMessage());
			} finally {
				done.countDown();
			}
		});
		try {
			if (!done.await(properties.suggestions().supplyBudget().toMillis(), TimeUnit.MILLISECONDS)) {
				LOG.info("The search for supplies took too long");
				worker.interrupt();
				problem.set("Die Suche danach hat zu lange gedauert. Versuche es noch einmal.");
			}
		} catch (InterruptedException e) {
			worker.interrupt();
			Thread.currentThread().interrupt();
		}
		List<@Nullable Supplied> list = new ArrayList<>();
		for (int i = 0; i < results.length(); i++) {
			list.add(results.get(i));
		}
		String reason = problem.get();
		return new SupplySearch(list, reason == null ? null
			: new SupplyProblem(list.stream().anyMatch(Objects::nonNull), reason));
	}

	/** Leads the round trip to the chosen supplies. */
	private @Nullable Supplied addSupplies(Candidate candidate, Criteria criteria) {
		Supply supply = criteria.supply();
		PoiService.Result found = pois.findAlong(candidate.coordinates(), supply.types(), supply.maxDistanceMeters(),
			Integer.MAX_VALUE);
		List<PoiService.Poi> stops = SupplyStops.choose(found.pois(), candidate.distance(), supply);
		List<Waypoint> waypoints = insert(stops, candidate);
		if (stops.isEmpty()) {
			return new Supplied(waypoints, new Route(candidate.coordinates(), candidate.distance(), candidate.ascent(), List.of(), List.of(),
				candidate.surfaces()),
				checkSupply(stops, List.of(), candidate.distance(), supply));
		}
		try {
			// the same calculation as for planning, so that the route does not change afterwards
			Route route = routes.calculateForSearch(waypoints, RouteMode.ROUND_TRIP, criteria.profile());
			List<PoiService.Poi> located = new ArrayList<>();
			for (int i = 0; i < waypoints.size(); i++) {
				String id = waypoints.get(i).poiId();
				if (id != null) {
					PoiService.Poi stop = stops.stream().filter(poi -> poi.id().equals(id)).findFirst().orElseThrow();
					located.add(stop.at(route.waypointDistances().get(i)));
				}
			}
			// the way to the supplies may lead past other places
			List<PoiService.Poi> nearby = pois.findAlong(route.coordinates(), supply.types(), supply.maxDistanceMeters(),
				Integer.MAX_VALUE).pois();
			List<PoiService.Poi> alternatives = SupplyStops.findAlternatives(nearby, located, route.distanceMeters(), supply);
			return new Supplied(waypoints, route, checkSupply(located, alternatives, route.distanceMeters(), supply));
		} catch (RoutingException e) {
			LOG.info("Could not lead a round trip to its supplies: {}", e.getMessage());
			return null;
		}
	}

	/** All waypoints in the order in which the round trip passes them. */
	private static List<Waypoint> insert(List<PoiService.Poi> stops, Candidate candidate) {
		List<Waypoint> result = new ArrayList<>();
		int next = 0;
		for (int i = 0; i < candidate.waypoints().size(); i++) {
			while (next < stops.size() && stops.get(next).distanceFromStart() < candidate.waypointDistances().get(i)) {
				result.add(toWaypoint(stops.get(next++)));
			}
			result.add(Waypoint.of(candidate.waypoints().get(i)));
		}
		stops.stream().skip(next).map(SuggestionService::toWaypoint).forEach(result::add);
		return result;
	}

	private static Waypoint toWaypoint(PoiService.Poi poi) {
		return new Waypoint(poi.lon(), poi.lat(), null, poi.id());
	}

	/** @param stops sorted by their distance from the start */
	static SupplyResult checkSupply(List<PoiService.Poi> stops, List<PoiService.Poi> alternatives, double distance, Supply supply) {
		double previous = 0;
		double longestGap = 0;
		for (PoiService.Poi stop : stops) {
			longestGap = Math.max(longestGap, stop.distanceFromStart() - previous);
			previous = stop.distanceFromStart();
		}
		longestGap = Math.max(longestGap, distance - previous);
		boolean halfway = stops.stream().anyMatch(stop -> SupplyStops.isHalfway(stop.distanceFromStart(), distance));
		boolean gapFits = supply.maxGapMeters() == null || longestGap <= supply.maxGapMeters();
		return new SupplyResult(longestGap, halfway, gapFits && (halfway || !supply.halfway()), stops, alternatives);
	}

	/** Without leading the round trip to its supplies, so that the search can prefer those that have some on their way. */
	private double estimateSupplyCost(Candidate candidate, Criteria criteria) {
		Supply wanted = criteria.supply();
		if (wanted == null) {
			return 0;
		}
		try {
			List<PoiService.Poi> found = pois.findAlong(candidate.coordinates(), wanted.types(), wanted.maxDistanceMeters(),
				Integer.MAX_VALUE).pois();
			List<PoiService.Poi> stops = SupplyStops.choose(found, candidate.distance(), wanted);
			List<PoiService.Poi> alternatives = SupplyStops.findAlternatives(found, stops, candidate.distance(), wanted);
			return supplyCost(checkSupply(stops, alternatives, candidate.distance(), wanted), candidate.distance(), wanted);
		} catch (PoiException e) {
			// the user is told when the supplies of the best ones are searched
			return 0;
		}
	}

	/** How far the supplies are from what was asked for, 0 is perfect. */
	private static double supplyCost(SupplyResult supply, double distance, Supply wanted) {
		double cost = wanted.halfway() && !supply.halfway() ? HALFWAY_COST : 0;
		if (wanted.maxGapMeters() != null) {
			cost += Math.max(0, supply.longestGapMeters() - wanted.maxGapMeters()) / distance;
		}
		int stops = supply.stops().size();
		if (stops > 0) {
			cost += NO_ALTERNATIVES_COST * (stops - supply.alternatives().size()) / stops;
		}
		return cost;
	}

	private Rated rate(Candidate candidate, Criteria criteria, @Nullable Supplied supplied, RiddenWays ridden) {
		Supply wanted = criteria.supply();
		double cost = candidate.cost();
		if (supplied == null) {
			return new Rated(new Suggestion(candidate.waypoints().stream().map(Waypoint::of).toList(),
				candidate.coordinates(), candidate.distance(), candidate.ascent(), candidate.distanceFits(),
				candidate.ascentFits(), candidate.riddenShare(), candidate.surfaces(), null), candidate.fits(),
				wanted == null ? cost : cost + NOT_CHECKED_COST);
		}
		Route route = supplied.route();
		SupplyResult supply = supplied.supply();
		cost += supplyCost(supply, route.distanceMeters(), wanted);
		boolean distanceFits = criteria.distance().fits(route.distanceMeters());
		boolean ascentFits = criteria.ascent() == null || criteria.ascent().fits(route.ascentMeters());
		Double riddenShare = candidate.riddenShare() == null ? null : ridden.share(route.coordinates());
		return new Rated(new Suggestion(supplied.waypoints(), route.coordinates(), route.distanceMeters(),
			route.ascentMeters(), distanceFits, ascentFits, riddenShare, route.surfaces(), supply), distanceFits && ascentFits, cost);
	}

	private record SupplySearch(List<@Nullable Supplied> results, @Nullable SupplyProblem problem) {
	}

	/** A round trip that leads to its supplies. */
	private record Supplied(List<Waypoint> waypoints, Route route, SupplyResult supply) {
	}

	private record Rated(Suggestion suggestion, boolean fits, double cost) {
	}

	/**
	 * @param calculated    number of round trips the suggestions were chosen from
	 * @param supplyProblem why supplies are missing, null if there was no problem
	 * @param covered       whether there is data about supplies everywhere, or they do not matter
	 * @param missingTrails why no round trip was led to trails, null if one was or if they do not matter
	 */
	public record Result(int calculated, List<Suggestion> suggestions, @Nullable SupplyProblem supplyProblem,
						 boolean covered, @Nullable MissingTrails missingTrails) {
	}

	public enum MissingTrails {
		NONE_NEARBY,
		/** The region is being imported. */
		IMPORTING,
		NO_DATA
	}

	/**
	 * @param partly whether at least some of the round trips lead to supplies
	 * @param reason what has happened and what to do about it, for the user
	 */
	public record SupplyProblem(boolean partly, String reason) {
	}

	/**
	 * @param waypoints   for a round trip, the first one is the start
	 * @param riddenShare part that has been ridden before, null without any recording
	 * @param surfaces    of the whole round trip
	 * @param supply      null if it was not asked for or could not be checked
	 */
	public record Suggestion(List<Waypoint> waypoints, List<Coordinate> coordinates, double distanceMeters,
							 double ascentMeters, boolean distanceFits, boolean ascentFits, @Nullable Double riddenShare,
							 List<SurfaceSection> surfaces, @Nullable SupplyResult supply) {
	}

	/**
	 * @param longestGapMeters longest distance without one of the stops
	 * @param fits             whether everything that was asked for is fulfilled
	 * @param stops            the supplies the round trip leads to
	 * @param alternatives     other ones nearby, at most one for each stop. The round trip does not lead to them.
	 */
	public record SupplyResult(double longestGapMeters, boolean halfway, boolean fits, List<PoiService.Poi> stops,
							   List<PoiService.Poi> alternatives) {
	}
}
