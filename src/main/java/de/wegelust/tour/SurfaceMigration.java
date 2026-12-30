package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.surface.SurfaceQueue;
import jakarta.annotation.PreDestroy;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds the surfaces to planned tours that were saved before Wegelust stored them. The tours themselves do not change.
 * Imported tours and rides are left to the {@link SurfaceQueue}, which only has to hurry with all the old ones.
 * Can be deleted, together with its test and {@link SurfaceQueue#hurry()}, as soon as it has run once everywhere.
 */
@Component
class SurfaceMigration {

	private static final Logger LOG = LoggerFactory.getLogger(SurfaceMigration.class);
	/** BRouter may start at the same time. */
	private static final int ATTEMPTS = 10;
	private static final Duration RETRY_DELAY = Duration.ofSeconds(30);

	/** A way may have been drawn more precisely since then. */
	private static final double TOLERANCE_METERS = 5;

	private final JdbcClient jdbc;
	private final TourRepository tours;
	private final RouteService routes;
	private final SurfaceQueue queue;
	private final JsonMapper mapper;
	private @Nullable Thread worker;

	SurfaceMigration(JdbcClient jdbc, TourRepository tours, RouteService routes, SurfaceQueue queue, JsonMapper mapper) {
		this.jdbc = jdbc;
		this.tours = tours;
		this.routes = routes;
		this.queue = queue;
		this.mapper = mapper;
	}

	/** In the background, because it takes a moment for each tour. What is missing after a restart is done then. */
	@EventListener(ApplicationReadyEvent.class)
	void start() {
		queue.hurry();
		worker = Thread.ofVirtual().name("surface-migration").start(() -> {
			try {
				migrate();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (RuntimeException e) {
				LOG.error("Could not add the surfaces to all tours, the next start continues", e);
			}
		});
	}

	@PreDestroy
	void stop() {
		if (worker != null) {
			worker.interrupt();
		}
	}

	void migrate() throws InterruptedException {
		List<Entry> entries = jdbc.sql("select id, user_id from tour where surfaces is null and mode <> 'IMPORTED' order by id")
			.query(Entry.class).list();
		if (entries.isEmpty()) {
			return;
		}
		LOG.info("Adding the surfaces to {} tours", entries.size());
		int migrated = 0;
		for (Entry entry : entries) {
			Tour tour = tours.findById(entry.userId, entry.id).orElse(null);
			if (tour == null) {
				continue;
			}
			try {
				Route route = calculate(tour);
				// not if somebody has saved it in the meantime
				migrated += jdbc.sql("update tour set surfaces = :surfaces::jsonb where id = :id and surfaces is null")
					.param("id", entry.id)
					.param("surfaces", mapper.writeValueAsString(transfer(route, tour.coordinates())))
					.update();
			} catch (RoutingException e) {
				if (e.isServiceUnavailable()) {
					throw e;
				}
				LOG.info("Tour {} stays without surfaces: {}", entry.id, e.getMessage());
				jdbc.sql("update tour set surfaces = '[]'::jsonb where id = :id and surfaces is null").param("id", entry.id).update();
			}
		}
		LOG.info("Added the surfaces to {} of {} tours", migrated, entries.size());
	}

	private Route calculate(Tour tour) throws InterruptedException {
		for (int attempt = 1; ; attempt++) {
			try {
				// as a part of a search, so that those who are planning do not have to wait
				return routes.calculateForSearch(tour.waypoints(), tour.mode(), tour.profile());
			} catch (RoutingException e) {
				if (!e.isServiceUnavailable() || attempt == ATTEMPTS) {
					throw e;
				}
				Thread.sleep(RETRY_DELAY);
			}
		}
	}

	/** The map may have changed since the tour was saved. Where the route takes another way now, the surface is unknown. */
	static List<SurfaceSection> transfer(Route route, List<Coordinate> line) {
		List<Coordinate> now = route.coordinates();
		double[] routeDistances = Geo.cumulativeDistances(now);
		Map<Edge, Surface> surfaces = new HashMap<>();
		for (int i = 1; i < routeDistances.length; i++) {
			surfaces.put(Edge.of(now.get(i - 1), now.get(i)), surfaceAt(route, (routeDistances[i - 1] + routeDistances[i]) / 2));
		}
		double[] distances = Geo.cumulativeDistances(line);
		List<SurfaceSection> result = new ArrayList<>();
		for (int i = 1; i < distances.length; i++) {
			Coordinate from = line.get(i - 1);
			Coordinate to = line.get(i);
			Surface surface = surfaces.get(Edge.of(from, to));
			if (surface == null) {
				// comparing all of them like this would take long
				Coordinate middle = new Coordinate((from.lon() + to.lon()) / 2, (from.lat() + to.lat()) / 2);
				Geo.Projection nearest = Geo.project(middle, now, routeDistances);
				surface = nearest.distance() <= TOLERANCE_METERS ? surfaceAt(route, nearest.along()) : Surface.UNKNOWN;
			}
			result.add(new SurfaceSection(surface, distances[i - 1], distances[i]));
		}
		return SurfaceSection.join(result);
	}

	private static Surface surfaceAt(Route route, double meters) {
		return route.surfaces().stream().filter(section -> meters <= section.toMeters()).findFirst()
			.map(SurfaceSection::surface).orElse(Surface.UNKNOWN);
	}

	private record Entry(long id, long userId) {
	}

	/** Two neighboring points, rounded to about a meter like the tours of the demo account. */
	private record Edge(long fromLon, long fromLat, long toLon, long toLat) {

		private static Edge of(Coordinate from, Coordinate to) {
			return new Edge(Math.round(from.lon() * 1e5), Math.round(from.lat() * 1e5), Math.round(to.lon() * 1e5), Math.round(to.lat() * 1e5));
		}
	}
}
