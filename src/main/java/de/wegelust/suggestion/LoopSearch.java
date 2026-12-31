package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider.Leg;
import de.wegelust.trail.TrailRun;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.ToDoubleFunction;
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
	/** The same for those that lead to known trails, because the best ones so far often are on the same hill. */
	private static final double NEW_TRAILS_PROBABILITY = 0.35;
	private static final double MAX_SIMILARITY = 0.5;
	/** The way to a hill is the same for all round trips there, as long as they use other trails. */
	private static final double MAX_SIMILARITY_WITH_TRAILS = 0.75;
	/** The search ends early when all suggestions are at least this good. */
	private static final double GOOD_COST = 0.25;
	/** How often a point is moved to a trail nearby, and how far compared to the length of the round trip. */
	private static final double TRAIL_PROBABILITY = 0.5;
	private static final double MAX_TRAIL_SHIFT = 0.1;
	/** How far a point is moved to known or new ways, compared to the length of the round trip. */
	private static final double MAX_WAYS_SHIFT = 0.05;
	/** How often the points of a variation are moved to new ways, otherwise the good ones would never stay. */
	private static final double NEW_WAYS_PROBABILITY = 0.5;
	/** They have many legs in common, so more of them can be calculated in the same time. */
	private static final int TRAILS_CANDIDATES_FACTOR = 3;
	private static final int MAX_FAILURES_WITHOUT_RESULT = 12;
	private static final Comparator<Rated> BEST_FIRST =
		Comparator.comparing((Rated rated) -> rated.candidate.fits()).reversed().thenComparingDouble(Rated::cost);

	private final RouteService routes;
	private final RiddenWays riddenWays;
	private final Criteria criteria;
	private final int maxSuggestions;
	private final int maxCandidates;
	private final BooleanSupplier cancelled;
	private final RandomGenerator random;
	/** What is added to the cost of a round trip because of the supplies on its way. */
	private final ToDoubleFunction<Candidate> supplyCost;
	private final double firstBearing;

	/** For mountain bikes where trails are known, otherwise null. */
	private final @Nullable TrailLoops trailLoops;
	/** Of the round trips that lead to known trails. */
	private final Map<Candidate, TrailLoops.Plan> plans = new IdentityHashMap<>();
	/** Their cost is without that of the {@link Newness}. */
	private final List<Rated> candidates = new ArrayList<>();
	/** Where trails begin that others have found on their way, for mountain bikes. */
	private final Set<Coordinate> trailStarts = new LinkedHashSet<>();
	private List<Rated> best = List.of();
	private int started;
	private int failures;
	private @Nullable RoutingException lastFailure;
	/** The regular time is up, the first round trip that matches the criteria ends the search. */
	private boolean overtime;
	private volatile boolean stopped;

	LoopSearch(RouteService routes, RiddenWays riddenWays, Criteria criteria, List<TrailRun> trails, int maxSuggestions, int maxCandidates,
			   ToDoubleFunction<Candidate> supplyCost, BooleanSupplier cancelled, RandomGenerator random) {
		this.routes = routes;
		this.riddenWays = riddenWays;
		this.criteria = criteria;
		this.maxSuggestions = maxSuggestions;
		this.maxCandidates = maxCandidates;
		this.supplyCost = supplyCost;
		this.cancelled = cancelled;
		this.random = random;
		this.trailLoops = trails.isEmpty() ? null
			: new TrailLoops(routes, criteria, trails, this::isStopped, new Random(random.nextLong()));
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
		return !best.isEmpty() && best.getFirst().candidate.fits();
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
		List<Candidate> found = best.stream().map(Rated::candidate).toList();
		return new Result(found.stream().map(this::simplify).toList(), candidates.size(), found.stream().anyMatch(plans::containsKey),
			newness());
	}

	/** The same round trip with fewer waypoints, calculated like for planning so that it does not change afterwards. */
	private Candidate simplify(Candidate candidate) {
		if (trailLoops == null || !plans.containsKey(candidate)) {
			return candidate;
		}
		try {
			return Candidate.of(trailLoops.routeNecessary(candidate.waypoints()), criteria, riddenWays)
				.filter(simplified -> simplified.fits() == candidate.fits()).orElse(candidate);
		} catch (RoutingException e) {
			return candidate;
		}
	}

	private void work() {
		while (!isStopped()) {
			try {
				Next next = next();
				if (next == null) {
					return;
				}
				TrailLoops.Plan plan = planTrails(next);
				List<Coordinate> stops = new ArrayList<>(List.of(criteria.start()));
				stops.addAll(plan == null ? next.shape.toCoordinates(criteria.start()) : trailLoops.toCoordinates(plan));
				stops.add(criteria.start());
				List<Leg> legs = plan == null ? routes.calculateLegs(stops, criteria.profile(), this::isStopped) : trailLoops.route(stops);
				Candidate.of(legs, criteria, riddenWays)
					.ifPresent(candidate -> add(new Rated(candidate, candidate.cost() + supplyCost.applyAsDouble(candidate)), plan));
			} catch (CancellationException e) {
				return;
			} catch (RoutingException e) {
				failed(e);
			}
		}
	}

	/** Null if no known trail fits, then any round trip will do. This asks for routes, so others must not have to wait for it. */
	private TrailLoops.@Nullable Plan planTrails(Next next) {
		if (trailLoops == null) {
			return null;
		}
		Candidate parent = next.parent;
		return (parent == null || next.plan == null ? trailLoops.create(next.best) : trailLoops.vary(next.plan, parent.distance())).orElse(null);
	}

	private synchronized @Nullable Next next() {
		if (started >= (trailLoops == null ? maxCandidates : TRAILS_CANDIDATES_FACTOR * maxCandidates)) {
			return null;
		}
		int index = started++;
		double newProbability = trailLoops == null ? NEW_SHAPE_PROBABILITY : NEW_TRAILS_PROBABILITY;
		Candidate parent = index < DIRECTIONS || best.isEmpty() || random.nextDouble() < newProbability ? null : chooseParent();
		return new Next(nextShape(index, parent), parent, parent == null ? null : plans.get(parent),
			best.stream().map(Rated::candidate).map(plans::get).filter(Objects::nonNull).toList());
	}

	/** Prefers the better ones at the beginning of the list. */
	private Candidate chooseParent() {
		double position = random.nextDouble();
		return best.get((int) (position * position * best.size())).candidate;
	}

	private LoopShape nextShape(int index, @Nullable Candidate parent) {
		if (index < DIRECTIONS) {
			return newShape(firstBearing + DIRECTION_ORDER[index] * 2 * Math.PI / DIRECTIONS);
		}
		if (parent == null) {
			return newShape(random.nextDouble(2 * Math.PI));
		}
		double scale = Math.clamp(criteria.distance().value() / parent.distance(), 0.5, 2);
		LoopShape shape = LoopShape.of(parent.waypoints()).vary(scale, random);
		return throughTrails(prefersNewWays() && random.nextDouble() < NEW_WAYS_PROBABILITY ? throughNewWays(shape) : shape);
	}

	/** Trails are only used if they are on the way, so some of the points have to be where one begins. */
	private LoopShape throughTrails(LoopShape shape) {
		if (trailStarts.isEmpty()) {
			return shape;
		}
		double maxShift = criteria.distance().value() * MAX_TRAIL_SHIFT;
		List<Coordinate> waypoints = new ArrayList<>(List.of(criteria.start()));
		for (Coordinate point : shape.toCoordinates(criteria.start())) {
			List<Coordinate> nearby = random.nextDouble() >= TRAIL_PROBABILITY ? List.of()
				: trailStarts.stream().filter(start -> Geo.distance(point, start) <= maxShift).toList();
			waypoints.add(nearby.isEmpty() ? point : nearby.get(random.nextInt(nearby.size())));
		}
		return LoopShape.of(waypoints);
	}

	/** Leading round trips there for the level below as well would make both nearly the same. */
	private boolean prefersNewWays() {
		return !riddenWays.isEmpty() && criteria.ways() == Criteria.Ways.NEW;
	}

	private LoopShape throughNewWays(LoopShape shape) {
		double maxShift = criteria.distance().value() * MAX_WAYS_SHIFT;
		List<Coordinate> waypoints = new ArrayList<>(List.of(criteria.start()));
		shape.toCoordinates(criteria.start()).forEach(point -> waypoints.add(riddenWays.leastKnownNear(point, maxShift, random)));
		return LoopShape.of(waypoints);
	}

	private LoopShape newShape(double bearing) {
		LoopShape shape = LoopShape.circle(bearing, criteria.distance().value(), random);
		if (prefersNewWays()) {
			return throughNewWays(shape);
		}
		if (criteria.ways() != Criteria.Ways.KNOWN || riddenWays.isEmpty()) {
			return shape;
		}
		double maxShift = criteria.distance().value() * MAX_WAYS_SHIFT;
		List<Coordinate> waypoints = new ArrayList<>(List.of(criteria.start()));
		shape.toCoordinates(criteria.start()).forEach(point ->
			waypoints.add(riddenWays.mostRiddenNear(point, maxShift).orElse(point)));
		return LoopShape.of(waypoints);
	}

	private synchronized void add(Rated rated, TrailLoops.@Nullable Plan plan) {
		if (stopped) {
			return;
		}
		Candidate candidate = rated.candidate;
		candidates.add(rated);
		if (plan != null) {
			plans.put(candidate, plan);
		}
		trailStarts.addAll(candidate.trailStarts());
		best = selectBest();
		if (overtime && hasMatch()) {
			stop();
		}
		if (candidates.size() >= DIRECTIONS && best.size() == maxSuggestions
			&& best.stream().allMatch(suggestion -> suggestion.candidate.fits() && suggestion.cost <= GOOD_COST)) {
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

	/** Those with another length say little about what is possible. */
	private Newness newness() {
		List<Candidate> known = candidates.stream().map(Rated::candidate).filter(candidate -> candidate.riddenShare() != null).toList();
		List<Candidate> fitting = known.stream().filter(Candidate::distanceFits).toList();
		return Newness.of(criteria.ways(), (fitting.isEmpty() ? known : fitting).stream().map(Candidate::riddenShare).toList());
	}

	/** The best round trips that are different enough from each other. */
	private List<Rated> selectBest() {
		// changes with each round trip that is found
		Newness newness = newness();
		List<Rated> selected = new ArrayList<>();
		for (Rated candidate : candidates.stream()
			.map(rated -> new Rated(rated.candidate, rated.cost + newness.cost(rated.candidate.riddenShare())))
			.sorted(BEST_FIRST).toList()) {
			if (selected.stream().noneMatch(other -> isSimilar(other.candidate, candidate.candidate))) {
				selected.add(candidate);
				if (selected.size() == maxSuggestions) {
					break;
				}
			}
		}
		return List.copyOf(selected);
	}

	private boolean isSimilar(Candidate a, Candidate b) {
		TrailLoops.Plan plan = plans.get(a);
		TrailLoops.Plan other = plans.get(b);
		return plan == null || other == null ? a.similarity(b) > MAX_SIMILARITY
			: plan.similarity(other) > MAX_SIMILARITY || a.similarity(b) > MAX_SIMILARITY_WITH_TRAILS;
	}

	/**
	 * What to calculate next.
	 *
	 * @param parent the round trip it is a variation of, or null
	 * @param plan   of the parent, null if it does not lead to known trails
	 * @param best   the plans of the best round trips so far
	 */
	private record Next(LoopShape shape, @Nullable Candidate parent, TrailLoops.@Nullable Plan plan,
						List<TrailLoops.Plan> best) {
	}

	/** @param cost of the round trip together with that of its supplies */
	private record Rated(Candidate candidate, double cost) {
	}

	/** @param withTrails whether any of the best ones was led to known trails */
	record Result(List<Candidate> best, int calculated, boolean withTrails, Newness newness) {
	}
}
