package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.CoordinateJson;
import de.wegelust.geo.SimplifiedLines;
import de.wegelust.poi.PoiRepository;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.TripDay;
import de.wegelust.routing.Waypoint;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Types;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.stream.Stream;

@Repository
public class TourRepository {

	private final JdbcClient jdbc;
	private final PoiRepository pois;
	private final CoordinateJson coordinateJson;
	private final SimplifiedLines simplifiedLines;
	private final JsonMapper mapper;
	private final ApplicationEventPublisher events;

	TourRepository(JdbcClient jdbc, PoiRepository pois, CoordinateJson coordinateJson,
				   SimplifiedLines simplifiedLines, JsonMapper mapper, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.pois = pois;
		this.coordinateJson = coordinateJson;
		this.simplifiedLines = simplifiedLines;
		this.mapper = mapper;
		this.events = events;
	}

	public List<TourSummary> findAll(long userId) {
		return jdbc.sql("""
				select id, name, mode, bike, distance_meters, ascent_meters, updated_at
				from tour where user_id = :userId order by updated_at desc, id desc""")
			.param("userId", userId)
			.query(TourSummary.class)
			.list();
	}

	public Optional<Tour> findById(long userId, long id) {
		return jdbc.sql("select * from tour where user_id = :userId and id = :id")
			.param("userId", userId)
			.param("id", id)
			.query((rs, _) -> new Row(
				new Tour(
					rs.getLong("id"),
					rs.getString("name"),
					RouteMode.valueOf(rs.getString("mode")),
					Bike.valueOf(rs.getString("bike")),
					rs.getString("profile") == null ? null : BikeProfile.valueOf(rs.getString("profile")),
					Arrays.asList(mapper.readValue(rs.getString("waypoints"), Waypoint[].class)),
					List.of(),
					List.of(),
					coordinateJson.read(rs.getString("coordinates")),
					rs.getDouble("distance_meters"),
					rs.getDouble("ascent_meters"),
					rs.getObject("max_day_distance_meters") == null ? null
						: new DayLimits(rs.getInt("max_day_distance_meters"), rs.getInt("max_day_ascent_meters")),
					rs.getObject("speed", Double.class),
					rs.getString("days") == null ? List.of()
						: Arrays.asList(mapper.readValue(rs.getString("days"), TripDay[].class)),
					rs.getString("surfaces") == null ? null
						: Arrays.asList(mapper.readValue(rs.getString("surfaces"), SurfaceSection[].class))),
				Arrays.asList(mapper.readValue(rs.getString("pois"), String[].class))))
			.optional()
			// not while reading the row, that would need a second connection
			.map(row -> withPlaces(userId, row));
	}

	/** Whether it is part of the application, for the demo account. Its visitors share it, so they must not change it. */
	public boolean isPrepared(long userId, long id) {
		return jdbc.sql("select exists(select from tour where user_id = :userId and id = :id and prepared)")
			.param("userId", userId)
			.param("id", id)
			.query(Boolean.class)
			.single();
	}

	private Tour withPlaces(long userId, Row row) {
		Tour tour = row.tour();
		List<String> passed = tour.waypoints().stream().map(Waypoint::poiId).filter(Objects::nonNull).distinct().toList();
		Map<String, RememberedPoi> places = pois.findByIds(userId,
			Stream.concat(row.remembered().stream(), passed.stream()).toList());
		return new Tour(tour.id(), tour.name(), tour.mode(), tour.bike(), tour.profile(), tour.waypoints(),
			row.remembered().stream().map(places::get).filter(Objects::nonNull).toList(),
			passed.stream().map(places::get).filter(Objects::nonNull).toList(),
			tour.coordinates(), tour.distanceMeters(), tour.ascentMeters(), tour.limits(), tour.speed(), tour.days(),
			tour.surfaces());
	}

	private String idsOf(List<RememberedPoi> places) {
		return mapper.writeValueAsString(places.stream().map(RememberedPoi::id).toList());
	}

	private @Nullable String daysOf(RouteMode mode, List<Waypoint> waypoints, Route route) {
		return mode == RouteMode.MULTI_DAY ? mapper.writeValueAsString(TripDay.of(waypoints, route)) : null;
	}

	/** The lines of all tours by id, with few points. */
	public Map<Long, List<Coordinate>> findAllSimplified(long userId) {
		return simplifiedLines.findAll("tour", userId);
	}

	/** Tells which lines have changed, by id. */
	public SortedMap<Long, String> findLineHashes(long userId) {
		return simplifiedLines.findHashes("tour", userId);
	}

	@Transactional
	public long insert(long userId, PlannedTour tour) {
		savePlaces(userId, tour);
		long id = withValues(jdbc.sql("""
				insert into tour (user_id, name, mode, bike, profile, waypoints, pois, coordinates, simplified, distance_meters, ascent_meters,
				  max_day_distance_meters, max_day_ascent_meters, speed, days, surfaces)
				values (:userId, :name, :mode, :bike, :profile, :waypoints::jsonb, :pois::jsonb, :coordinates::jsonb, :simplified::jsonb, :distance,
				  :ascent, :maxDayDistance, :maxDayAscent, :speed, :days::jsonb, :surfaces::jsonb)
				returning id"""), userId, tour)
			.query(Long.class)
			.single();
		events.publishEvent(new ToursChanged(userId));
		return id;
	}

	@Transactional
	public void update(long userId, long id, PlannedTour tour) {
		savePlaces(userId, tour);
		withValues(jdbc.sql("""
				update tour set name = :name, mode = :mode, bike = :bike, profile = :profile,
				  waypoints = :waypoints::jsonb, pois = :pois::jsonb, coordinates = :coordinates::jsonb, simplified = :simplified::jsonb, distance_meters = :distance, ascent_meters = :ascent,
				  max_day_distance_meters = :maxDayDistance, max_day_ascent_meters = :maxDayAscent, speed = :speed, days = :days::jsonb,
				  surfaces = :surfaces::jsonb, updated_at = now()
				where user_id = :userId and id = :id"""), userId, tour)
			.param("id", id)
			.update();
		pois.deleteUnused(userId);
		events.publishEvent(new ToursChanged(userId));
	}

	private void savePlaces(long userId, PlannedTour tour) {
		pois.lock(userId);
		pois.save(userId, tour.pois());
		pois.save(userId, tour.waypointPois());
	}

	private JdbcClient.StatementSpec withValues(JdbcClient.StatementSpec statement, long userId, PlannedTour tour) {
		DayLimits limits = tour.mode() == RouteMode.MULTI_DAY ? tour.limits() : null;
		Route route = tour.route();
		return statement
			.param("userId", userId)
			.param("name", tour.name())
			.param("mode", tour.mode().name())
			.param("bike", tour.profile().bike().name())
			.param("profile", tour.profile().name())
			.param("waypoints", mapper.writeValueAsString(tour.waypoints()))
			.param("pois", idsOf(tour.pois()))
			.param("coordinates", coordinateJson.write(route.coordinates()))
			.param("simplified", simplifiedLines.write(route.coordinates()))
			.param("distance", route.distanceMeters())
			.param("ascent", route.ascentMeters())
			.param("maxDayDistance", limits == null ? null : limits.distanceMeters(), Types.INTEGER)
			.param("maxDayAscent", limits == null ? null : limits.ascentMeters(), Types.INTEGER)
			.param("speed", tour.speed(), Types.DOUBLE)
			.param("days", daysOf(tour.mode(), tour.waypoints(), route), Types.VARCHAR)
			.param("surfaces", mapper.writeValueAsString(route.surfaces()));
	}

	public void rename(long userId, long id, String name) {
		jdbc.sql("update tour set name = :name, updated_at = now() where user_id = :userId and id = :id")
			.param("userId", userId)
			.param("id", id)
			.param("name", name)
			.update();
	}

	/** Of an imported tour. Mountain bikes use other ways, so its surfaces have to be found again. */
	public void changeBike(long userId, long id, Bike bike) {
		jdbc.sql("""
				update tour set bike = :bike, updated_at = now(),
				  surfaces = case when (bike = 'MTB') = (:bike = 'MTB') then surfaces end
				where user_id = :userId and id = :id and mode = 'IMPORTED'""")
			.param("userId", userId)
			.param("id", id)
			.param("bike", bike.name())
			.update();
	}

	/** @return the id, or empty if the same route has been imported before */
	@Transactional
	public Optional<Long> insertImported(long userId, String name, Bike bike, List<RememberedPoi> remembered, List<Coordinate> coordinates,
										 double distance, double ascent, String hash) {
		pois.lock(userId);
		Optional<Long> id = jdbc.sql("""
				insert into tour (user_id, name, mode, bike, waypoints, pois, coordinates, simplified, distance_meters, ascent_meters,
				  content_hash)
				values (:userId, :name, 'IMPORTED', :bike, '[]'::jsonb, :pois::jsonb, :coordinates::jsonb, :simplified::jsonb, :distance, :ascent, :hash)
				on conflict (user_id, content_hash) do nothing
				returning id""")
			.param("userId", userId)
			.param("name", name)
			.param("bike", bike.name())
			.param("pois", idsOf(remembered))
			.param("coordinates", coordinateJson.write(coordinates))
			.param("simplified", simplifiedLines.write(coordinates))
			.param("distance", distance)
			.param("ascent", ascent)
			.param("hash", hash)
			.query(Long.class)
			.optional();
		if (id.isPresent()) {
			pois.save(userId, remembered);
			events.publishEvent(new ToursChanged(userId));
		}
		return id;
	}

	/** The route has been changed where it comes from. The user may have changed the name and the bike here, so they stay. */
	public void replaceImported(long userId, long id, List<Coordinate> coordinates, double distance, double ascent, String hash) {
		jdbc.sql("""
				update tour set coordinates = :coordinates::jsonb, simplified = :simplified::jsonb, distance_meters = :distance, ascent_meters = :ascent,
				  content_hash = :hash, surfaces = null, updated_at = now()
				where user_id = :userId and id = :id and mode = 'IMPORTED'""")
			.param("userId", userId)
			.param("id", id)
			.param("coordinates", coordinateJson.write(coordinates))
			.param("simplified", simplifiedLines.write(coordinates))
			.param("distance", distance)
			.param("ascent", ascent)
			.param("hash", hash)
			.update();
		events.publishEvent(new ToursChanged(userId));
	}

	public Optional<Long> findImported(long userId, String hash) {
		return jdbc.sql("select id from tour where user_id = :userId and content_hash = :hash")
			.param("userId", userId)
			.param("hash", hash)
			.query(Long.class)
			.optional();
	}

	@Transactional
	public void delete(long userId, long id) {
		pois.lock(userId);
		jdbc.sql("delete from tour where user_id = :userId and id = :id").param("userId", userId).param("id", id).update();
		pois.deleteUnused(userId);
		events.publishEvent(new ToursChanged(userId));
	}

	/** @param remembered the ids of the remembered places, which the tour does not contain yet */
	private record Row(Tour tour, List<String> remembered) {
	}
}
