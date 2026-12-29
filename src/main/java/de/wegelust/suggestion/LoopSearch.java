package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;

/**
 * Looks for round trips that match the criteria. It starts with one in every direction and then varies the best ones.
 * That way it finds out by itself in which direction there are, for example, enough hills.
 */
class LoopSearch {

	private static final int DIRECTIONS = 8;
	/** Opposite directions first, in case there is only time for a few. */
	private static final int[] DIRECTION_ORDER = {0, 4, 2, 6, 1, 5, 3, 7};
	/** Part of the later round trips that start all over instead of varying a good one. */
	private static final double NEW_SHAPE_PROBABILITY = 0.15;
	private static final double MAX_SIMILARITY = 0.5;
	/** The search ends early when all suggestions are at least this good. */
	private static final double GOOD_COST = 0.25;
	private static final int MAX_FAILURES_WITHOUT_RESULT = 12;
	private static final Comparator<Candidate> BEST_FIRST =
		Comparator.comparing(Candidate::fits).reversed().thenComparingDouble(Candidate::cost);

	private final RouteService routes;
	private final RiddenWays riddenWays;
	private final Criteria criteria;
	private final int maxSuggestions;
	private final int maxCandidates;
	private final BooleanSupplier cancelled;
	private final RandomGenerator random;
	private final double firstBearing;

	private final List<Candidate> candidates = new ArrayList<>();
	private List<Candidate> best = List.of();
	private int started;
	private int failures;
	private @Nullable RoutingException lastFailure;
	/** The regular time is up, the first round trip that matches the criteria ends the search. */
	private boolean overtime;
	private volatile boolean stopped;

	LoopSearch(RouteService routes, RiddenWays riddenWays, Criteria criteria, int maxSuggestions, int maxCandidates,
			   BooleanSupplier cancelled, RandomGenerator random) {
		this.routes = routes;
		this.riddenWays = riddenWays;
		this.criteria = criteria;
		this.maxSuggestions = maxSuggestions;
		this.maxCandidates = maxCandidates;
		this.cancelled = cancelled;
		this.random = random;
		this.firstBearing = random.nextDouble(2 * Math.PI / DIRECTIONS);
	}

	/**
	 * Returns when the time is up, or earlier if there are enough good round trips. Without any that matches the criteria it
	 * continues until there is one, but not longer than the maximum.
	 */
	Result run(Duration timeBudget, Duration maxTimeBudget, int parallelism) {
		CountDownLatch running = new CountDownLatch(parallelism);
		for (int i = 0; i < parallelism; i++) {
			Thread.ofVirtual().name("loop-search-", i).start(() -> {
				try {
					work();
				} finally {
					running.countDown();
				}
			});
		}
		try {
			if (!running.await(timeBudget.toMillis(), TimeUnit.MILLISECONDS) && needsOvertime()) {
				running.await(maxTimeBudget.minus(timeBudget).toMillis(), TimeUnit.MILLISECONDS);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			stop();
		}
		return result();
	}

	private synchronized boolean needsOvertime() {
		overtime = !hasMatch();
		return overtime;
	}

	/** Those that match the criteria come first. */
	private boolean hasMatch() {
		return !best.isEmpty() && best.getFirst().fits();
	}

	void stop() {
		stopped = true;
	}

	boolean isStopped() {
		return stopped || cancelled.getAsBoolean();
	}

	private synchronized Result result() {
		if (best.isEmpty()) {
			throw lastFailure != null ? lastFailure : RoutingException.noRoute(
				"In der verfügbaren Zeit wurde keine Runde fertig. Versuche es mit einer kürzeren Strecke.");
		}
		return new Result(best, candidates.size());
	}

	private void work() {
		while (!isStopped()) {
			LoopShape shape = next();
			if (shape == null) {
				return;
			}
			List<Coordinate> stops = new ArrayList<>(List.of(criteria.start()));
			stops.addAll(shape.toCoordinates(criteria.start()));
			stops.add(criteria.start());
			try {
				Candidate.of(routes.calculateLegs(stops, criteria.profile(), this::isStopped), criteria, riddenWays)
					.ifPresent(this::add);
			} catch (CancellationException e) {
				return;
			} catch (RoutingException e) {
				failed(e);
			}
		}
	}

	private synchronized @Nullable LoopShape next() {
		if (started >= maxCandidates) {
			return null;
		}
		int index = started++;
		if (index < DIRECTIONS) {
			return newShape(firstBearing + DIRECTION_ORDER[index] * 2 * Math.PI / DIRECTIONS);
		}
		if (best.isEmpty() || random.nextDouble() < NEW_SHAPE_PROBABILITY) {
			return newShape(random.nextDouble(2 * Math.PI));
		}
		// squared to prefer the better ones at the beginning of the list
		double position = random.nextDouble();
		Candidate parent = best.get((int) (position * position * best.size()));
		double scale = Math.clamp(criteria.distance().value() / parent.distance(), 0.5, 2);
		return LoopShape.of(parent.waypoints()).vary(scale, random);
	}

	private LoopShape newShape(double bearing) {
		LoopShape shape = LoopShape.circle(bearing, criteria.distance().value(), random);
		if (criteria.ways() != Criteria.Ways.KNOWN || riddenWays.isEmpty()) {
			return shape;
		}
		double maxShift = criteria.distance().value() * 0.05;
		List<Coordinate> waypoints = new ArrayList<>(List.of(criteria.start()));
		shape.toCoordinates(criteria.start()).forEach(point ->
			waypoints.add(riddenWays.mostRiddenNear(point, maxShift).orElse(point)));
		return LoopShape.of(waypoints);
	}

	private synchronized void add(Candidate candidate) {
		if (stopped) {
			return;
		}
		candidates.add(candidate);
		best = selectBest();
		if (overtime && hasMatch()) {
			stop();
		}
		if (candidates.size() >= DIRECTIONS && best.size() == maxSuggestions
			&& best.stream().allMatch(suggestion -> suggestion.fits() && suggestion.cost() <= GOOD_COST)) {
			stop();
		}
	}

	private synchronized void failed(RoutingException e) {
		failures++;
		lastFailure = e;
		if (e.isServiceUnavailable() || candidates.isEmpty() && failures >= MAX_FAILURES_WITHOUT_RESULT) {
			stop();
		}
	}

	/** The best round trips that are different enough from each other. */
	private List<Candidate> selectBest() {
		List<Candidate> selected = new ArrayList<>();
		for (Candidate candidate : candidates.stream().sorted(BEST_FIRST).toList()) {
			if (selected.stream().noneMatch(other -> other.similarity(candidate) > MAX_SIMILARITY)) {
				selected.add(candidate);
				if (selected.size() == maxSuggestions) {
					break;
				}
			}
		}
		return List.copyOf(selected);
	}

	record Result(List<Candidate> best, int calculated) {
	}
}
