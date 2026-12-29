package de.wegelust.routing;

import de.wegelust.WegelustProperties;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

@Service
public class RouteService {

	private final RoutingProvider provider;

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
		this.executor = Executors.newFixedThreadPool(parallelism);
		this.searches = Executors.newFixedThreadPool(Math.max(1, parallelism - 1));
	}

	/**
	 * Every leg is routed on its own. That tells exactly where the waypoints are on the route,
	 * which is needed to insert further ones in the right place.
	 */
	public Route calculate(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile) {
		return calculate(waypoints, mode, profile, stops -> calculateLegs(stops, profile, () -> false, executor));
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

		List<Coordinate> coordinates = new ArrayList<>();
		List<Double> waypointDistances = new ArrayList<>(List.of(0.0));
		List<Double> legAscents = new ArrayList<>();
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
			distance += Geo.length(leg.coordinates());
			ascent += leg.ascentMeters();
			legAscents.add(leg.ascentMeters());
			waypointDistances.add(distance);
		}
		return new Route(coordinates, distance, ascent, waypointDistances, legAscents);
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

	private static RoutingProvider.Leg join(CompletableFuture<RoutingProvider.Leg> future) {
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
