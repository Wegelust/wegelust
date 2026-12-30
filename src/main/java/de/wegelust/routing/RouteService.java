package de.wegelust.routing;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.WegelustProperties;
import jakarta.annotation.PreDestroy;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.List;

@Service
public class RouteService {

	/** Between the waypoints, as the crow flies. */
	private static final double MAX_METERS = 5_000_000;
	private static final Duration MAX_DURATION = Duration.ofMinutes(2);

	private final RoutingProvider provider;
	/** Of a single route, so that there is always one left for others. */
	private final int parallelLegs;

	/** Shared by all calculations, so that BRouter never receives more requests than it can handle. */
	private final ExecutorService executor;

	/** Leaves one of the threads above to those who are planning, so that they do not have to wait for a search. */
	private final ExecutorService searches;

	@Autowired
	RouteService(RoutingProvider provider, WegelustProperties properties) {
		this(provider, properties.brouter().effectiveParallelism());
	}

	public RouteService(RoutingProvider provider, int parallelism) {
		this.provider = provider;
		this.parallelLegs = Math.max(1, parallelism - 1);
		this.executor = Executors.newFixedThreadPool(parallelism);
		this.searches = Executors.newFixedThreadPool(Math.max(1, parallelism - 1));
	}

	/**
	 * Every leg is routed on its own. That tells exactly where the waypoints are on the route,
	 * which is needed to insert further ones in the right place.
	 */
	public Route calculate(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile) {
		return calculate(waypoints, mode, profile, stops -> calculateFairly(stops, profile));
	}

	/** The same as {@link #calculate}, as a part of a search. */
	public Route calculateForSearch(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile) {
		return calculate(waypoints, mode, profile, stops -> calculateLegs(stops, profile, () -> false));
	}

	private static Route calculate(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile,
								   Function<List<Coordinate>, List<RoutingProvider.Leg>> router) {
		if (mode == RouteMode.IMPORTED) {
			throw new IllegalArgumentException("Imported routes can not be calculated");
		}
		if (waypoints.size() < 2) {
			throw RoutingException.noRoute("Für eine Route sind mindestens zwei Wegpunkte nötig.");
		}
		List<Coordinate> stops = new ArrayList<>(waypoints.stream().map(Waypoint::toCoordinate).toList());
		if (mode == RouteMode.ROUND_TRIP) {
			stops.add(stops.getFirst());
		}

		if (Geo.length(stops) > MAX_METERS) {
			throw RoutingException.noRoute("Die Wegpunkte liegen zu weit auseinander. Zusammen sind höchstens 5.000 km möglich.");
		}

		List<Coordinate> coordinates = new ArrayList<>();
		List<Double> waypointDistances = new ArrayList<>(List.of(0.0));
		List<Double> legAscents = new ArrayList<>();
		List<SurfaceSection> surfaces = new ArrayList<>();
		double distance = 0;
		double ascent = 0;
		for (RoutingProvider.Leg leg : router.apply(stops)) {
			List<Coordinate> points = leg.coordinates();
			if (!coordinates.isEmpty()) {
				distance += Geo.distance(coordinates.getLast(), points.getFirst());
				if (coordinates.getLast().equals(points.getFirst())) {
					points = points.subList(1, points.size());
				}
			}
			coordinates.addAll(points);
			double start = distance;
			distance += Geo.length(leg.coordinates());
			if (leg.surfaces().isEmpty()) {
				surfaces.add(new SurfaceSection(Surface.UNKNOWN, start, distance));
			}
			leg.surfaces().forEach(section ->
				surfaces.add(new SurfaceSection(section.surface(), start + section.fromMeters(), start + section.toMeters())));
			ascent += leg.ascentMeters();
			legAscents.add(leg.ascentMeters());
			waypointDistances.add(distance);
		}
		return new Route(coordinates, distance, ascent, waypointDistances, legAscents, SurfaceSection.join(surfaces));
	}

	/**
	 * Routes from each stop to the next one, for a search.
	 *
	 * @param cancelled legs that have not been started when this becomes true are skipped with a
	 *                  {@link CancellationException}
	 */
	public List<RoutingProvider.Leg> calculateLegs(List<Coordinate> stops, BikeProfile profile, BooleanSupplier cancelled) {
		return calculateLegs(stops, profile, cancelled, task -> searches.execute(() -> CompletableFuture.runAsync(task, executor).join()));
	}

	/** Routes between each pair of stops, for a search. Null where there is no way. */
	List<RoutingProvider.@Nullable Leg> findLegs(List<List<Coordinate>> pairs, BikeProfile profile) {
		List<CompletableFuture<RoutingProvider.@Nullable Leg>> futures = pairs.stream()
			.map(pair -> CompletableFuture.<RoutingProvider.@Nullable Leg>supplyAsync(() -> {
				try {
					return provider.route(pair.getFirst(), pair.getLast(), profile);
				} catch (RoutingException e) {
					if (e.isServiceUnavailable()) {
						throw e;
					}
					return null;
				}
			}, task -> searches.execute(() -> CompletableFuture.runAsync(task, executor).join())))
			.toList();
		return futures.stream().map(RouteService::join).toList();
	}

	/**
	 * A route with many waypoints must not keep others waiting. After each leg it queues up again, and it stops at the first
	 * error or if it takes too long.
	 */
	private List<RoutingProvider.Leg> calculateFairly(List<Coordinate> stops, BikeProfile profile) {
		RoutingProvider.Leg[] legs = new RoutingProvider.Leg[stops.size() - 1];
		AtomicInteger next = new AtomicInteger();
		AtomicInteger missing = new AtomicInteger(legs.length);
		CompletableFuture<Void> done = new CompletableFuture<>();
		long end = System.nanoTime() + MAX_DURATION.toNanos();
		Runnable worker = new Runnable() {
			@Override
			public void run() {
				int leg = next.getAndIncrement();
				if (leg >= legs.length || done.isDone()) {
					return;
				}
				try {
					if (System.nanoTime() > end) {
						throw RoutingException.unavailable("Die Berechnung dauert zu lange. Versuche es mit weniger Wegpunkten.", null);
					}
					legs[leg] = provider.route(stops.get(leg), stops.get(leg + 1), profile);
					if (missing.decrementAndGet() == 0) {
						done.complete(null);
					} else {
						executor.execute(this);
					}
				} catch (Throwable e) {
					done.completeExceptionally(e);
				}
			}
		};
		for (int i = 0; i < Math.min(parallelLegs, legs.length); i++) {
			executor.execute(worker);
		}
		join(done);
		return List.of(legs);
	}

	private List<RoutingProvider.Leg> calculateLegs(List<Coordinate> stops, BikeProfile profile, BooleanSupplier cancelled,
													Executor threads) {
		List<CompletableFuture<RoutingProvider.Leg>> futures = new ArrayList<>();
		for (int i = 1; i < stops.size(); i++) {
			Coordinate from = stops.get(i - 1);
			Coordinate to = stops.get(i);
			futures.add(CompletableFuture.supplyAsync(() -> {
				if (cancelled.getAsBoolean()) {
					throw new CancellationException();
				}
				return provider.route(from, to, profile);
			}, threads));
		}
		return futures.stream().map(RouteService::join).toList();
	}

	private static <T> T join(CompletableFuture<T> future) {
		try {
			return future.join();
		} catch (CompletionException e) {
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw e;
		}
	}

	@PreDestroy
	public void close() {
		searches.shutdownNow();
		executor.shutdownNow();
	}
}
