package de.radtour.tour;

import de.radtour.geo.Coordinate;
import de.radtour.geo.CoordinateJson;
import de.radtour.poi.RememberedPoi;
import de.radtour.routing.BikeProfile;
import de.radtour.routing.Route;
import de.radtour.routing.RouteMode;
import de.radtour.routing.Waypoint;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class TourRepository {

	private final JdbcClient jdbc;
	private final CoordinateJson coordinateJson;
	private final JsonMapper mapper;

	TourRepository(JdbcClient jdbc, CoordinateJson coordinateJson, JsonMapper mapper) {
		this.jdbc = jdbc;
		this.coordinateJson = coordinateJson;
		this.mapper = mapper;
	}

	public List<TourSummary> findAll() {
		return jdbc.sql("""
				select id, name, mode, profile, distance_meters, ascent_meters, updated_at
				from tour order by updated_at desc, id desc""")
			.query(TourSummary.class)
			.list();
	}

	public Optional<Tour> findById(long id) {
		return jdbc.sql("select * from tour where id = :id")
			.param("id", id)
			.query((rs, _) -> new Tour(
				rs.getLong("id"),
				rs.getString("name"),
				RouteMode.valueOf(rs.getString("mode")),
				rs.getString("profile") == null ? null : BikeProfile.valueOf(rs.getString("profile")),
				Arrays.asList(mapper.readValue(rs.getString("waypoints"), Waypoint[].class)),
				Arrays.asList(mapper.readValue(rs.getString("pois"), RememberedPoi[].class)),
				coordinateJson.read(rs.getString("coordinates")),
				rs.getDouble("distance_meters"),
				rs.getDouble("ascent_meters")))
			.optional();
	}

	/** The lines of all tours by id. */
	public Map<Long, List<Coordinate>> findAllCoordinates() {
		Map<Long, List<Coordinate>> lines = new LinkedHashMap<>();
		jdbc.sql("select id, coordinates from tour order by id")
			.query(rs -> {
				lines.put(rs.getLong("id"), coordinateJson.read(rs.getString("coordinates")));
			});
		return lines;
	}

	public long insert(String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints,
					   List<RememberedPoi> pois, Route route) {
		return jdbc.sql("""
				insert into tour (name, mode, profile, waypoints, pois, coordinates, distance_meters, ascent_meters)
				values (:name, :mode, :profile, :waypoints::jsonb, :pois::jsonb, :coordinates::jsonb, :distance,
				  :ascent)
				returning id""")
			.param("name", name)
			.param("mode", mode.name())
			.param("profile", profile.name())
			.param("waypoints", mapper.writeValueAsString(waypoints))
			.param("pois", mapper.writeValueAsString(pois))
			.param("coordinates", coordinateJson.write(route.coordinates()))
			.param("distance", route.distanceMeters())
			.param("ascent", route.ascentMeters())
			.query(Long.class)
			.single();
	}

	public void update(long id, String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints,
					   List<RememberedPoi> pois, Route route) {
		jdbc.sql("""
				update tour set name = :name, mode = :mode, profile = :profile, waypoints = :waypoints::jsonb,
				  pois = :pois::jsonb, coordinates = :coordinates::jsonb, distance_meters = :distance, ascent_meters = :ascent,
				  updated_at = now()
				where id = :id""")
			.param("id", id)
			.param("name", name)
			.param("mode", mode.name())
			.param("profile", profile.name())
			.param("waypoints", mapper.writeValueAsString(waypoints))
			.param("pois", mapper.writeValueAsString(pois))
			.param("coordinates", coordinateJson.write(route.coordinates()))
			.param("distance", route.distanceMeters())
			.param("ascent", route.ascentMeters())
			.update();
	}

	public void rename(long id, String name) {
		jdbc.sql("update tour set name = :name, updated_at = now() where id = :id")
			.param("id", id)
			.param("name", name)
			.update();
	}

	/** @return the id, or empty if the same route has been imported before */
	public Optional<Long> insertImported(String name, List<RememberedPoi> pois, List<Coordinate> coordinates, double distance,
										 double ascent, String hash) {
		return jdbc.sql("""
				insert into tour (name, mode, waypoints, pois, coordinates, distance_meters, ascent_meters, content_hash)
				values (:name, 'IMPORTED', '[]'::jsonb, :pois::jsonb, :coordinates::jsonb, :distance, :ascent, :hash)
				on conflict (content_hash) do nothing
				returning id""")
			.param("name", name)
			.param("pois", mapper.writeValueAsString(pois))
			.param("coordinates", coordinateJson.write(coordinates))
			.param("distance", distance)
			.param("ascent", ascent)
			.param("hash", hash)
			.query(Long.class)
			.optional();
	}

	public Optional<Long> findImported(String hash) {
		return jdbc.sql("select id from tour where content_hash = :hash")
			.param("hash", hash)
			.query(Long.class)
			.optional();
	}

	public void delete(long id) {
		jdbc.sql("delete from tour where id = :id").param("id", id).update();
	}
}
