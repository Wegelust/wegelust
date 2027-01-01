package de.wegelust.demo;

import de.wegelust.geo.Coordinate;
import de.wegelust.importing.ImportService;
import de.wegelust.poi.PoiRepository;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.RecordingsChanged;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import de.wegelust.tour.PlannedTour;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.ToursChanged;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** The tours and rides for trying Wegelust. They are part of the application, scripts/create-demo-data.py has created them. */
@Component
class DemoData {

	private final JdbcClient jdbc;
	private final TourRepository tours;
	private final PoiRepository pois;
	private final ImportService importService;
	private final ResourcePatternResolver resources;
	private final JsonMapper mapper;
	private final ApplicationEventPublisher events;

	DemoData(JdbcClient jdbc, TourRepository tours, PoiRepository pois, ImportService importService, ResourcePatternResolver resources,
			 JsonMapper mapper, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.tours = tours;
		this.pois = pois;
		this.importService = importService;
		this.resources = resources;
		this.mapper = mapper;
		this.events = events;
	}

	/** Replaces everything the user has stored, including the settings. Until this is complete others see what was there before. */
	@Transactional
	void reset(long userId) {
		for (String table : List.of("tour", "recording", "poi")) {
			jdbc.sql("delete from " + table + " where user_id = :userId").param("userId", userId).update();
		}
		resetSettings(userId);
		try {
			// the newest one is on top of the list
			for (Resource file : files("tours/*.json").reversed()) {
				Plan plan = mapper.readValue(file.getContentAsByteArray(), Plan.class);
				tours.insert(userId, new PlannedTour(plan.name, plan.mode, plan.profile, plan.waypoints, plan.pois, plan.waypointPois,
					plan.limits, plan.speed, plan.route.toRoute()));
			}
			jdbc.sql("update tour set prepared = true where user_id = :userId").param("userId", userId).update();
			for (Bike bike : List.of(Bike.ROAD, Bike.GRAVEL)) {
				for (Resource file : files("rides/" + bike.name().toLowerCase() + "/*.gpx")) {
					importService.importRide(userId, bike, file.getContentAsByteArray());
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		events.publishEvent(new RecordingsChanged(userId));
	}

	/** Removes what visitors have added or chosen. Everything else stays, so that nobody loses the page they are looking at. */
	@Transactional
	void clean(long userId) {
		pois.lock(userId);
		jdbc.sql("delete from tour where user_id = :userId and not prepared").param("userId", userId).update();
		pois.deleteUnused(userId);
		resetSettings(userId);
		events.publishEvent(new ToursChanged(userId));
	}

	private void resetSettings(long userId) {
		for (String table : List.of("settings", "trip_form")) {
			jdbc.sql("delete from " + table + " where user_id = :userId").param("userId", userId).update();
			jdbc.sql("insert into " + table + " (user_id) values (:userId)").param("userId", userId).update();
		}
	}

	private List<Resource> files(String pattern) throws IOException {
		return Arrays.stream(resources.getResources("classpath:/demo/" + pattern))
			.sorted(Comparator.comparing(file -> Objects.requireNonNull(file.getFilename()))).toList();
	}

	private record Plan(String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints, List<RememberedPoi> pois,
						List<RememberedPoi> waypointPois, @Nullable DayLimits limits, @Nullable Double speed, Line route) {
	}

	/** As in the answers of the API, where a coordinate is an array. */
	private record Line(List<double[]> coordinates, double distanceMeters, double ascentMeters, List<Double> waypointDistances,
						List<Double> legAscents, List<SurfaceSection> surfaces) {

		private Route toRoute() {
			return new Route(coordinates.stream().map(Coordinate::fromArray).toList(), distanceMeters, ascentMeters,
				waypointDistances, legAscents, surfaces);
		}
	}
}
