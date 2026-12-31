package de.wegelust.suggestion;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.geo.Grid;
import de.wegelust.geo.Grid.Cell;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider.Leg;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;

/**
 * Looks for other ways for a part of a route. They lead through random points next to the previous way, and the points of the
 * best ones are then moved.
 */
class SectionSearch {

	/** Of those that do not vary another one. */
	private static final int FIRST_CANDIDATES = 12;
	private static final double NEW_POINTS_PROBABILITY = 0.25;
	/** For each point between the ends, up to the maximum. */
	private static final double METERS_PER_POINT = 12_000;
	private static final int MAX_POINTS = 5;
	/** How far away a point is, compared to the length of the way it is responsible for. */
	private static final double MAX_SHIFT = 0.4;
	private static final double MAX_VARIATION = 0.15;
	/** How far a point is moved to known or new ways, compared to the length of the section. */
	private static final double WAYS_SHIFT = 0.05;
	private static final double NEW_WAYS_PROBABILITY = 0.5;
	/** What has more in common with the previous way is not worth changing it. */
	private static final double MAX_SIMILARITY_TO_PREVIOUS = 0.75;
	private static final double MAX_SIMILARITY = 0.65;
	private static final int MAX_FAILURES_WITHOUT_RESULT = 12;

	private final RouteService routes;
	private final RiddenWays riddenWays;
	private final Section section;
	private final BikeProfile profile;
	private final Criteria.Ways ways;
	private final int maxResults;
	private final int maxCandidates;
	private final BooleanSupplier cancelled;
	private final RandomGenerator random;
	private final double length;
	private final double[] distances;
	private final Set<Cell> previousCells;

	private final List<Found> found = new ArrayList<>();
	private List<Found> best = List.of();
	private int started;
	private int calculated;
	private int failures;
	private @Nullable RoutingException lastFailure;
	private volatile boolean stopped;

	SectionSearch(RouteService routes, RiddenWays riddenWays, Section section, BikeProfile profile, Criteria.Ways ways,
				  int maxResults, int maxCandidates, BooleanSupplier cancelled, RandomGenerator random) {
		this.routes = routes;
		this.riddenWays = riddenWays;
		this.section = section;
		this.profile = profile;
		this.ways = ways;
		this.maxResults = maxResults;
		this.maxCandidates = maxCandidates;
		this.cancelled = cancelled;
		this.random = random;
		this.distances = Geo.cumulativeDistances(section.line());
		this.length = distances[distances.length - 1];
		this.previousCells = Grid.cells(section.line());
	}

	/** Returns when the time is up, or earlier if enough has been compared. It finds nothing if there is only one way. */
	Result run(Duration timeBudget, int parallelism) {
		CountDownLatch running = new CountDownLatch(parallelism);
		for (int i = 0; i < parallelism; i++) {
			Thread.ofVirtual().name("section-search-", i).start(() -> {
				try {
					work();
				} finally {
					running.countDown();
				}
			});
		}
		try {
			running.await(timeBudget.toMillis(), TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			stopped = true;
		}
		return result();
	}

	private synchronized Result result() {
		RoutingException reason = lastFailure;
		if (reason != null && (calculated == 0 || best.isEmpty() && reason.isServiceUnavailable())) {
			throw reason;
		}
		return new Result(best.stream().map(Found::candidate).toList(), calculated);
	}

	private boolean isStopped() {
		return stopped || cancelled.getAsBoolean();
	}

	private void work() {
		while (!isStopped()) {
			try {
				List<Point> points = next();
				if (points == null) {
					return;
				}
				List<List<Leg>> legs = new ArrayList<>();
				Coordinate from = section.start();
				double fromMeters = 0;
				for (int i = 0; i <= section.places().size(); i++) {
					boolean isLast = i == section.places().size();
					Coordinate to = isLast ? section.end() : section.places().get(i).toCoordinate();
					double toMeters = isLast ? Double.MAX_VALUE : section.placeMeters().get(i);
					List<Coordinate> stops = new ArrayList<>(List.of(from));
					for (Point point : points) {
						if (point.meters >= fromMeters && point.meters < toMeters) {
							stops.add(point.place);
						}
					}
					stops.add(to);
					legs.add(routes.calculateLegs(stops, profile, this::isStopped));
					from = to;
					fromMeters = toMeters;
				}
				add(points, SectionCandidate.of(legs, section, profile, riddenWays).orElse(null));
			} catch (CancellationException e) {
				return;
			} catch (RoutingException e) {
				failed(e);
			}
		}
	}

	/** The points of the next way in their order, or null if there have been enough. */
	private synchronized @Nullable List<Point> next() {
		if (started >= maxCandidates) {
			return null;
		}
		int index = started++;
		if (index == 0 && !section.isLoop()) {
			// the points of the previous way may have been a detour
			return List.of();
		}
		if (index < FIRST_CANDIDATES || best.isEmpty() || random.nextDouble() < NEW_POINTS_PROBABILITY) {
			return newPoints();
		}
		List<Point> parent = best.get(random.nextInt(best.size())).points;
		return parent.isEmpty() ? newPoints() : vary(parent);
	}

	private List<Point> newPoints() {
		int most = Math.clamp(Math.round(length / METERS_PER_POINT), 1, MAX_POINTS);
		// with a single one a round trip would only lead there and back
		int count = section.isLoop() ? random.nextInt(2, Math.max(most, 2) + 1) : 1 + random.nextInt(most);
		double share = length / count;
		List<Point> points = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			double meters = (i + random.nextDouble(0.2, 0.8)) * share;
			Coordinate place = move(at(meters), share * MAX_SHIFT);
			points.add(new Point(meters, switch (ways) {
				case KNOWN -> riddenWays.mostRiddenNear(place, length * WAYS_SHIFT).orElse(place);
				case NEW -> riddenWays.leastKnownNear(place, length * WAYS_SHIFT, random);
				case SOME_NEW, MANY_NEW -> place;
			}));
		}
		return points;
	}

	private List<Point> vary(List<Point> parent) {
		double shift = length / parent.size() * MAX_VARIATION;
		boolean toNewWays = ways == Criteria.Ways.NEW && random.nextDouble() < NEW_WAYS_PROBABILITY;
		return parent.stream().map(point -> {
			Coordinate place = move(point.place, shift);
			return new Point(point.meters, toNewWays ? riddenWays.leastKnownNear(place, length * WAYS_SHIFT, random) : place);
		}).toList();
	}

	private Coordinate move(Coordinate place, double maxMeters) {
		return Geo.move(place, maxMeters * Math.sqrt(random.nextDouble()), random.nextDouble(2 * Math.PI));
	}

	private Coordinate at(double meters) {
		int index = 0;
		while (index < distances.length - 1 && distances[index] < meters) {
			index++;
		}
		return section.line().get(index);
	}

	private synchronized void add(List<Point> points, @Nullable SectionCandidate candidate) {
		if (stopped) {
			return;
		}
		calculated++;
		if (candidate != null && Grid.similarity(candidate.cells(), previousCells) <= MAX_SIMILARITY_TO_PREVIOUS) {
			found.add(new Found(points, candidate));
			best = selectBest();
		}
	}

	private synchronized void failed(RoutingException e) {
		failures++;
		lastFailure = e;
		if (e.isServiceUnavailable() || calculated == 0 && failures >= MAX_FAILURES_WITHOUT_RESULT) {
			stopped = true;
		}
	}

	/** The best ones that are different enough from each other. */
	private List<Found> selectBest() {
		// changes with each way that is found
		Newness newness = Newness.of(ways, found.stream().map(way -> way.candidate.riddenShare()).filter(Objects::nonNull).toList());
		List<Found> selected = new ArrayList<>();
		for (Found way : found.stream().sorted(Comparator.comparingDouble(
			way -> way.candidate.cost() + newness.cost(way.candidate.riddenShare()))).toList()) {
			if (selected.stream().noneMatch(other -> Grid.similarity(other.candidate.cells(), way.candidate.cells()) > MAX_SIMILARITY)) {
				selected.add(way);
				if (selected.size() == maxResults) {
					break;
				}
			}
		}
		return List.copyOf(selected);
	}

	/** @param meters where it belongs to on the previous way */
	private record Point(double meters, Coordinate place) {
	}

	private record Found(List<Point> points, SectionCandidate candidate) {
	}

	/** @param best the best ones first, empty if there is no other way */
	record Result(List<SectionCandidate> best, int calculated) {
	}
}
