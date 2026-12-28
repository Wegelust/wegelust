package de.radtour.routing;

import de.radtour.geo.Coordinate;
import de.radtour.geo.Geo;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class RouteService {

	private final RoutingProvider provider;

	// BRouter is started with four threads
	private final ExecutorService executor = Executors.newFixedThreadPool(4);

	RouteService(RoutingProvider provider) {
		this.provider = provider;
	}

	/**
	 * Every leg is routed on its own. That tells exactly where the waypoints are on the route,
	 * which is needed to insert further ones in the right place.
	 */
	public Route calculate(List<Waypoint> waypoints, RouteMode mode, BikeProfile profile) {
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

		List<CompletableFuture<RoutingProvider.Leg>> futures = new ArrayList<>();
		for (int i = 1; i < stops.size(); i++) {
			Coordinate from = stops.get(i - 1);
			Coordinate to = stops.get(i);
			futures.add(CompletableFuture.supplyAsync(() -> provider.route(from, to, profile), executor));
		}

		List<Coordinate> coordinates = new ArrayList<>();
		List<Double> waypointDistances = new ArrayList<>(List.of(0.0));
		double distance = 0;
		double ascent = 0;
		for (CompletableFuture<RoutingProvider.Leg> future : futures) {
			RoutingProvider.Leg leg = join(future);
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
			waypointDistances.add(distance);
		}
		return new Route(coordinates, distance, ascent, waypointDistances);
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
	void shutdown() {
		executor.shutdownNow();
	}
}
