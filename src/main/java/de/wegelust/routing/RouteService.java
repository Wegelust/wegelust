package de.wegelust.routing;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.WegelustProperties;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import jakarta.annotation.PreDestroy;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.List;
import java.util.Map;

@Service
public class RouteService implements MeterBinder {

	/** Between the waypoints, as the crow flies. */
	private static final double MAX_METERS = 5_000_000;
	private static final Duration MAX_DURATION = Duration.ofMinutes(2);
	/** About 65 MB. A route of 100 km has 4,600. */
	private static final int MAX_REMEMBERED_POINTS = 1_000_000;
	private static final RoutingProvider.Leg GIVEN_UP = new RoutingProvider.Leg(List.of(), 0);

	private final RoutingProvider provider;
	/** Of a single route, so that there is always one left for others. */
	private final int parallelLegs;

	/** Shared by all calculations, so that BRouter never receives more requests than it can handle. */
	private final ExecutorService executor;

	/** Leaves one of the threads above to those who are planning, so that they do not have to wait for a search. */
	private final ExecutorService searches;

	/** Only these threads plan for the shared account, so there are always some of the above without its legs, which may take long. */
	private final ExecutorService demo;

	/** Calculations that somebody is waiting for. Guarded by this object, like the waiting for none of them. */
	private int urgent;

	/** For a short way in the background. Mostly it takes some milliseconds, but a few ones never end. */
	private final Duration patience;
	private final AtomicReference<@Nullable Object> givenUp = new AtomicReference<>();

	/**
	 * Legs of planned routes, so that a change only calculates those that are new. They are already shared while they are being
	 * calculated, because BRouter can not be stopped. Failed ones are not kept.
	 */
	private final AsyncCache<LegKey, RoutingProvider.Leg> plannedLegs = Caffeine.newBuilder()
		.expireAfterAccess(Duration.ofMinutes(10))
		.maximumWeight(MAX_REMEMBERED_POINTS).weigher((LegKey _, RoutingProvider.Leg leg) -> leg.coordinates().size())
		// makes room at once, not some time later
		.executor(Runnable::run)
		.buildAsync();
	private final LongAdder rememberedLegs = new LongAdder();
	private final LongAdder calculatedLegs = new LongAdder();

	@Autowired
	RouteService(RoutingProvider provider, WegelustProperties properties) {
		this(provider, properties.brouter().effectiveParallelism());
	}

	public RouteService(RoutingProvider provider, int parallelism) {
		this(provider, parallelism, Duration.ofSeconds(5));
	}

	RouteService(RoutingProvider provider, int parallelism, Duration patience) {
		this.patience = patience;
		this.provider = provider;
		this.parallelLegs = Math.max(1, parallelism - 1);
		this.executor = Executors.newFixedThreadPool(parallelism);
		this.searches = Executors.newFixedThreadPool(Math.max(1, parallelism - 1));
		this.demo = Executors.newFixedThreadPool(Math.max(1, parallelism / 2));
	}

	/**
	 * Every leg is routed on its own. That tells exactly where the waypoints are on the route,
	 * which is needed to insert further ones in the right place.
	 */
	public Route calculate(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile) {
		return calculate(waypoints, mode, profile, new CompletableFuture<>());
	}

	/**
	 * @param stopped when this is completed the calculation ends at once with a {@link CancellationException}. Only the legs
	 *                that BRouter is already looking for are finished.
	 */
	public Route calculate(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile, CompletableFuture<Void> stopped) {
		return calculate(waypoints, mode, profile, stopped, executor);
	}

	/** The same for the shared account, whose visitors only get a part of the threads altogether. */
	public Route calculateForDemo(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile, CompletableFuture<Void> stopped) {
		return calculate(waypoints, mode, profile, stopped,
			task -> demo.execute(() -> CompletableFuture.runAsync(task, executor).join()));
	}

	private Route calculate(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile, CompletableFuture<Void> stopped,
							Executor threads) {
		return urgently(() -> calculate(waypoints, mode, profile, stops -> calculateFairly(stops, profile, stopped, threads)));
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
			surfaces.addAll(leg.surfacesFrom(distance));
			distance += Geo.length(leg.coordinates());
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
		return urgently(() -> calculateLegs(stops, profile, cancelled,
			task -> searches.execute(() -> CompletableFuture.runAsync(task, executor).join())));
	}

	/**
	 * The same for a search whose routes have many legs in common.
	 *
	 * @param known legs by their two stops. New ones are added, so it has to allow several threads.
	 */
	public List<RoutingProvider.Leg> calculateLegs(List<Coordinate> stops, BikeProfile profile, BooleanSupplier cancelled,
												   Map<List<Coordinate>, RoutingProvider.Leg> known) {
		return urgently(() -> {
			List<CompletableFuture<RoutingProvider.Leg>> futures = new ArrayList<>();
			for (int i = 1; i < stops.size(); i++) {
				List<Coordinate> pair = List.of(stops.get(i - 1), stops.get(i));
				RoutingProvider.Leg leg = known.get(pair);
				futures.add(leg != null ? CompletableFuture.completedFuture(leg) : CompletableFuture.supplyAsync(() -> {
					if (cancelled.getAsBoolean()) {
						throw new CancellationException();
					}
					RoutingProvider.Leg found = provider.route(pair.getFirst(), pair.getLast(), profile);
					known.put(pair, found);
					return found;
				}, task -> searches.execute(() -> CompletableFuture.runAsync(task, executor).join())));
			}
			return futures.stream().map(RouteService::join).toList();
		});
	}

	/**
	 * Routes between each pair of stops, for a search. Null where there is no way.
	 *
	 * @param forDemo whether it is for the shared account, whose visitors only get a part of the threads altogether
	 */
	List<RoutingProvider.@Nullable Leg> findLegs(List<List<Coordinate>> pairs, BikeProfile profile, boolean forDemo) {
		ExecutorService share = forDemo ? demo : searches;
		return urgently(() -> {
			List<CompletableFuture<RoutingProvider.@Nullable Leg>> futures = pairs.stream()
				.map(pair -> CompletableFuture.<RoutingProvider.@Nullable Leg>supplyAsync(() -> findLeg(pair, profile),
					task -> share.execute(() -> CompletableFuture.runAsync(task, executor).join())))
				.toList();
			return futures.stream().map(RouteService::join).toList();
		});
	}

	/**
	 * Routes between each pair of stops, for work in the background that nobody is waiting for. As long as there are other
	 * calculations no further pair is started. Null where there is no way, and without coordinates where it takes too long to
	 * find one.
	 *
	 * @param parallelism how many pairs are routed at the same time
	 */
	public List<RoutingProvider.@Nullable Leg> findLegsWhenIdle(List<List<Coordinate>> pairs, BikeProfile profile, int parallelism)
			throws InterruptedException {
		Semaphore running = new Semaphore(parallelism);
		AtomicBoolean failed = new AtomicBoolean();
		List<CompletableFuture<RoutingProvider.@Nullable Leg>> futures = new ArrayList<>();
		for (List<Coordinate> pair : pairs) {
			running.acquire();
			if (failed.get()) {
				running.release();
				break;
			}
			awaitIdle();
			futures.add(findLegOrGiveUp(pair, profile)
				.whenComplete((_, error) -> {
					if (error != null) {
						failed.set(true);
					}
					running.release();
				}));
		}
		// interruptible, unlike joining them
		running.acquire(parallelism);
		return futures.stream().map(RouteService::join).toList();
	}

	/** BRouter does not stop then, so only one is given up at a time. Otherwise there would soon be none left for others. */
	private CompletableFuture<RoutingProvider.@Nullable Leg> findLegOrGiveUp(List<Coordinate> pair, BikeProfile profile) {
		CompletableFuture<RoutingProvider.@Nullable Leg> result = new CompletableFuture<>();
		executor.execute(() -> {
			CompletableFuture.delayedExecutor(patience.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
				if (!result.isDone() && givenUp.compareAndSet(null, result) && !result.complete(GIVEN_UP)) {
					givenUp.set(null);
				}
			});
			try {
				result.complete(findLeg(pair, profile));
			} catch (Throwable e) {
				result.completeExceptionally(e);
			} finally {
				givenUp.compareAndSet(result, null);
			}
		});
		return result;
	}

	private RoutingProvider.@Nullable Leg findLeg(List<Coordinate> pair, BikeProfile profile) {
		try {
			return provider.route(pair.getFirst(), pair.getLast(), profile);
		} catch (RoutingException e) {
			if (e.isServiceUnavailable()) {
				throw e;
			}
			return null;
		}
	}

	private <T> T urgently(Supplier<T> calculation) {
		synchronized (this) {
			urgent++;
		}
		try {
			return calculation.get();
		} finally {
			synchronized (this) {
				urgent--;
				notifyAll();
			}
		}
	}

	private synchronized void awaitIdle() throws InterruptedException {
		while (urgent > 0) {
			wait();
		}
	}

	/**
	 * A route with many waypoints must not keep others waiting. After each leg it queues up again, and it stops at the first
	 * error or if it takes too long.
	 */
	private List<RoutingProvider.Leg> calculateFairly(List<Coordinate> stops, BikeProfile profile, CompletableFuture<Void> stopped,
													 Executor threads) {
		RoutingProvider.Leg[] legs = new RoutingProvider.Leg[stops.size() - 1];
		AtomicInteger next = new AtomicInteger();
		AtomicInteger missing = new AtomicInteger(legs.length);
		CompletableFuture<Void> done = new CompletableFuture<>();
		stopped.thenRun(() -> done.completeExceptionally(new CancellationException("The calculation has been stopped")));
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
					// it may be calculated for another route, then this thread is free for others
					findPlannedLeg(new LegKey(stops.get(leg), stops.get(leg + 1), profile))
						.whenComplete((found, error) -> finish(leg, found, error));
				} catch (Throwable e) {
					done.completeExceptionally(e);
				}
			}

			private void finish(int leg, RoutingProvider.@Nullable Leg found, @Nullable Throwable error) {
				if (error != null) {
					done.completeExceptionally(error);
					return;
				}
				legs[leg] = found;
				if (missing.decrementAndGet() == 0) {
					done.complete(null);
					return;
				}
				try {
					threads.execute(this);
				} catch (RejectedExecutionException e) {
					done.completeExceptionally(e);
				}
			}
		};
		for (int i = 0; i < Math.min(parallelLegs, legs.length); i++) {
			threads.execute(worker);
		}
		join(done);
		return List.of(legs);
	}

	/** Calculates the leg in this thread, unless another one is already doing that or has done it. */
	private CompletableFuture<RoutingProvider.Leg> findPlannedLeg(LegKey key) {
		CompletableFuture<RoutingProvider.Leg> own = new CompletableFuture<>();
		CompletableFuture<RoutingProvider.Leg> known = plannedLegs.asMap().putIfAbsent(key, own);
		if (known != null) {
			rememberedLegs.increment();
			return known;
		}
		calculatedLegs.increment();
		try {
			own.complete(provider.route(key.from(), key.to(), key.profile()));
		} catch (Throwable e) {
			own.completeExceptionally(e);
		}
		return own;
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

	/** How much work the remembered legs save. Those of searches are not remembered. */
	@Override
	public void bindTo(MeterRegistry registry) {
		FunctionCounter.builder("wegelust.planned.legs", rememberedLegs, LongAdder::sum).tag("source", "remembered").register(registry);
		FunctionCounter.builder("wegelust.planned.legs", calculatedLegs, LongAdder::sum).tag("source", "calculated").register(registry);
	}

	/** For tests, in which the same leg has different answers. */
	public void forgetLegs() {
		plannedLegs.synchronous().invalidateAll();
	}

	private record LegKey(Coordinate from, Coordinate to, BikeProfile profile) {
	}

	@PreDestroy
	public void close() {
		searches.shutdownNow();
		demo.shutdownNow();
		executor.shutdownNow();
	}
}
