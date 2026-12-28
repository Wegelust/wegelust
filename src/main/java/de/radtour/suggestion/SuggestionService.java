package de.radtour.suggestion;

import de.radtour.RadtourProperties;
import de.radtour.geo.Coordinate;
import de.radtour.heatmap.HeatmapService;
import de.radtour.poi.PoiException;
import de.radtour.poi.PoiService;
import de.radtour.routing.RouteService;
import de.radtour.routing.Waypoint;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.random.RandomGenerator;

/** Suggests round trips. */
@Service
public class SuggestionService {

	private static final Logger LOG = LoggerFactory.getLogger(SuggestionService.class);

	/** Also limits the number of requests to the public Overpass server. */
	private static final int MAX_SUGGESTIONS = 6;
	/** Supplies between these parts of the distance count as halfway. */
	private static final double HALFWAY_FROM = 0.4;
	private static final double HALFWAY_TO = 0.6;
	private static final double HALFWAY_COST = 0.5;
	private static final double NOT_CHECKED_COST = 0.5;

	private final RouteService routes;
	private final HeatmapService heatmap;
	private final PoiService pois;
	private final RadtourProperties properties;
	private final AtomicReference<LoopSearch> current = new AtomicReference<>();

	SuggestionService(RouteService routes, HeatmapService heatmap, PoiService pois, RadtourProperties properties) {
		this.routes = routes;
		this.heatmap = heatmap;
		this.pois = pois;
		this.properties = properties;
	}

	/** There is only one user, so a new search replaces the previous one if that is still running. */
	public Result suggest(Criteria criteria) {
		LoopSearch search = new LoopSearch(routes, heatmap.riddenWays(), criteria, MAX_SUGGESTIONS,
			properties.suggestions().maxCandidates(), RandomGenerator.getDefault());
		LoopSearch previous = current.getAndSet(search);
		if (previous != null) {
			previous.stop();
		}
		// each round trip consists of several legs, two at a time are enough to keep all threads busy
		int parallelism = Math.min(2, properties.brouter().effectiveParallelism());
		long startedAt = System.nanoTime();
		LoopSearch.Result found = search.run(properties.suggestions().timeBudget(), parallelism);
		LOG.info("Calculated {} round trips in {} ms", found.calculated(),
			Duration.ofNanos(System.nanoTime() - startedAt).toMillis());

		List<@Nullable SupplyResult> supplies = criteria.supply() == null || current.get() != search ? null
			: findSupplies(found.best(), criteria.supply());
		List<Rated> rated = new ArrayList<>();
		for (int i = 0; i < found.best().size(); i++) {
			rated.add(rate(found.best().get(i), criteria.supply(), supplies == null ? null : supplies.get(i)));
		}
		return new Result(found.calculated(), rated.stream()
			.sorted(Comparator.comparing(Rated::fits).reversed().thenComparingDouble(Rated::cost))
			.map(Rated::suggestion)
			.toList());
	}

	/** Elements are null if the search failed or did not finish in time. */
	private List<@Nullable SupplyResult> findSupplies(List<Candidate> candidates, Criteria.Supply supply) {
		AtomicReferenceArray<@Nullable SupplyResult> results = new AtomicReferenceArray<>(candidates.size());
		CountDownLatch done = new CountDownLatch(1);
		// one after the other to go easy on the public server
		Thread worker = Thread.ofVirtual().name("supply-search").start(() -> {
			try {
				for (int i = 0; i < candidates.size() && !Thread.currentThread().isInterrupted(); i++) {
					results.set(i, findSupply(candidates.get(i), supply));
				}
			} catch (PoiException e) {
				LOG.info("Could not search supplies for all suggestions: {}", e.getMessage());
			} finally {
				done.countDown();
			}
		});
		try {
			if (!done.await(properties.suggestions().supplyBudget().toMillis(), TimeUnit.MILLISECONDS)) {
				LOG.info("The search for supplies took too long");
				worker.interrupt();
			}
		} catch (InterruptedException e) {
			worker.interrupt();
			Thread.currentThread().interrupt();
		}
		List<@Nullable SupplyResult> list = new ArrayList<>();
		for (int i = 0; i < results.length(); i++) {
			list.add(results.get(i));
		}
		return list;
	}

	private @Nullable SupplyResult findSupply(Candidate candidate, Criteria.Supply supply) {
		PoiService.Result found = pois.findAlong(candidate.coordinates(), supply.types(), supply.maxDistanceMeters(),
			supply.maxGapMeters() == null ? Integer.MAX_VALUE : supply.maxGapMeters());
		if (found.tooShort()) {
			return null;
		}
		double previous = 0;
		double longestGap = 0;
		boolean halfway = false;
		for (PoiService.Poi poi : found.pois()) {
			double position = poi.distanceFromStart();
			longestGap = Math.max(longestGap, position - previous);
			previous = position;
			halfway |= position >= HALFWAY_FROM * candidate.distance() && position <= HALFWAY_TO * candidate.distance();
		}
		longestGap = Math.max(longestGap, candidate.distance() - previous);
		boolean gapFits = supply.maxGapMeters() == null || longestGap <= supply.maxGapMeters();
		return new SupplyResult(longestGap, halfway, gapFits && (halfway || !supply.halfway()));
	}

	private static Rated rate(Candidate candidate, Criteria.@Nullable Supply wanted, @Nullable SupplyResult supply) {
		double cost = candidate.cost();
		if (wanted != null && supply == null) {
			cost += NOT_CHECKED_COST;
		} else if (wanted != null) {
			if (wanted.maxGapMeters() != null) {
				cost += Math.max(0, supply.longestGapMeters() - wanted.maxGapMeters()) / candidate.distance();
			}
			if (wanted.halfway() && !supply.halfway()) {
				cost += HALFWAY_COST;
			}
		}
		List<Waypoint> waypoints = candidate.waypoints().stream()
			.map((Coordinate point) -> new Waypoint(point.lon(), point.lat(), null, null))
			.toList();
		return new Rated(new Suggestion(waypoints, candidate.coordinates(), candidate.distance(), candidate.ascent(),
			candidate.distanceFits(), candidate.ascentFits(), candidate.riddenShare(), supply), candidate.fits(), cost);
	}

	private record Rated(Suggestion suggestion, boolean fits, double cost) {
	}

	/** @param calculated number of round trips the suggestions were chosen from */
	public record Result(int calculated, List<Suggestion> suggestions) {
	}

	/**
	 * @param waypoints   for a round trip, the first one is the start
	 * @param riddenShare part that has been ridden before, null without any recording
	 * @param supply      null if it was not asked for or could not be checked
	 */
	public record Suggestion(List<Waypoint> waypoints, List<Coordinate> coordinates, double distanceMeters,
							 double ascentMeters, boolean distanceFits, boolean ascentFits, @Nullable Double riddenShare,
							 @Nullable SupplyResult supply) {
	}

	/** @param fits whether everything that was asked for is fulfilled */
	public record SupplyResult(double longestGapMeters, boolean halfway, boolean fits) {
	}
}
