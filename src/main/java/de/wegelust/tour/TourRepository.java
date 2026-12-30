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

	/**
	 * @param waypointPois the places that waypoints refer to
	 * @param limits       only stored for trips of several days
	 * @param speed        average in km/h, null for that of the bike
	 */
	@Transactional
	public long insert(long userId, String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints,
					   List<RememberedPoi> remembered, List<RememberedPoi> waypointPois, @Nullable DayLimits limits,
					   @Nullable Double speed, Route route) {
		pois.lock(userId);
		pois.save(userId, remembered);
		pois.save(userId, waypointPois);
		DayLimits stored = mode == RouteMode.MULTI_DAY ? limits : null;
		long id = jdbc.sql("""
				insert into tour (user_id, name, mode, bike, profile, waypoints, pois, coordinates, simplified, distance_meters, ascent_meters,
				  max_day_distance_meters, max_day_ascent_meters, speed, days, surfaces)
				values (:userId, :name, :mode, :bike, :profile, :waypoints::jsonb, :pois::jsonb, :coordinates::jsonb, :simplified::jsonb, :distance,
				  :ascent, :maxDayDistance, :maxDayAscent, :speed, :days::jsonb, :surfaces::jsonb)
				returning id""")
			.param("userId", userId)
			.param("name", name)
			.param("mode", mode.name())
			.param("bike", profile.bike().name())
			.param("profile", profile.name())
			.param("waypoints", mapper.writeValueAsString(waypoints))
			.param("pois", idsOf(remembered))
			.param("coordinates", coordinateJson.write(route.coordinates()))
			.param("simplified", simplifiedLines.write(route.coordinates()))
			.param("distance", route.distanceMeters())
			.param("ascent", route.ascentMeters())
			.param("maxDayDistance", stored == null ? null : stored.distanceMeters(), Types.INTEGER)
			.param("maxDayAscent", stored == null ? null : stored.ascentMeters(), Types.INTEGER)
			.param("speed", speed, Types.DOUBLE)
			.param("days", daysOf(mode, waypoints, route), Types.VARCHAR)
			.param("surfaces", mapper.writeValueAsString(route.surfaces()))
			.query(Long.class)
			.single();
		events.publishEvent(new ToursChanged(userId));
		return id;
	}

	/**
	 * @param waypointPois the places that waypoints refer to
	 * @param limits       only stored for trips of several days
	 * @param speed        average in km/h, null for that of the bike
	 */
	@Transactional
	public void update(long userId, long id, String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints,
					   List<RememberedPoi> remembered, List<RememberedPoi> waypointPois, @Nullable DayLimits limits,
					   @Nullable Double speed, Route route) {
		pois.lock(userId);
		pois.save(userId, remembered);
		pois.save(userId, waypointPois);
		DayLimits stored = mode == RouteMode.MULTI_DAY ? limits : null;
		jdbc.sql("""
				update tour set name = :name, mode = :mode, bike = :bike, profile = :profile,
				  waypoints = :waypoints::jsonb, pois = :pois::jsonb, coordinates = :coordinates::jsonb, simplified = :simplified::jsonb, distance_meters = :distance, ascent_meters = :ascent,
				  max_day_distance_meters = :maxDayDistance, max_day_ascent_meters = :maxDayAscent, speed = :speed, days = :days::jsonb,
				  surfaces = :surfaces::jsonb, updated_at = now()
				where user_id = :userId and id = :id""")
			.param("userId", userId)
			.param("id", id)
			.param("name", name)
			.param("mode", mode.name())
			.param("bike", profile.bike().name())
			.param("profile", profile.name())
			.param("waypoints", mapper.writeValueAsString(waypoints))
			.param("pois", idsOf(remembered))
			.param("coordinates", coordinateJson.write(route.coordinates()))
			.param("simplified", simplifiedLines.write(route.coordinates()))
			.param("distance", route.distanceMeters())
			.param("ascent", route.ascentMeters())
			.param("maxDayDistance", stored == null ? null : stored.distanceMeters(), Types.INTEGER)
			.param("maxDayAscent", stored == null ? null : stored.ascentMeters(), Types.INTEGER)
			.param("speed", speed, Types.DOUBLE)
			.param("days", daysOf(mode, waypoints, route), Types.VARCHAR)
			.param("surfaces", mapper.writeValueAsString(route.surfaces()))
			.update();
		pois.deleteUnused(userId);
		events.publishEvent(new ToursChanged(userId));
	}

	public void rename(long userId, long id, String name) {
		jdbc.sql("update tour set name = :name, updated_at = now() where user_id = :userId and id = :id")
			.param("userId", userId)
			.param("id", id)
			.param("name", name)
			.update();
	}

	public void changeBike(long userId, long id, Bike bike) {
		jdbc.sql("update tour set bike = :bike, updated_at = now() where user_id = :userId and id = :id")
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
