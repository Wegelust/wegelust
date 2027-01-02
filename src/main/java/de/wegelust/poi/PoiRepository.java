package de.wegelust.poi;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.function.Function;
import java.util.Map;

import static java.util.stream.Collectors.toMap;

/** The places tours refer to. Each is stored once for a user, so all their tours have the same information about it. */
@Repository
public class PoiRepository {

	private final JdbcClient jdbc;

	PoiRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** One change after the other for each user. Otherwise a place could be removed that another tour is just about to use. */
	public void lock(long userId) {
		jdbc.sql("select id from app_user where id = :userId for no key update").param("userId", userId).query(Long.class).optional();
	}

	/** Those that no tour refers to any longer. */
	public void deleteUnused(long userId) {
		jdbc.sql("""
				delete from poi where user_id = :userId and id not in (
				  select jsonb_array_elements_text(pois) from tour where user_id = :userId
				  union
				  select waypoint ->> 'poiId' from tour, jsonb_array_elements(waypoints) waypoint
				  where user_id = :userId and waypoint ->> 'poiId' is not null)""")
			.param("userId", userId).update();
	}

	/**
	 * Places that are already known are updated, for all tours of the user. Only those of prepared tours stay as they are,
	 * because all visitors of the demo account see them.
	 */
	public void save(long userId, Collection<RememberedPoi> pois) {
		for (RememberedPoi poi : pois) {
			jdbc.sql("""
					insert into poi as known (user_id, id, type, name, opening_hours, website, bike_friendly, tents, lon, lat)
					values (:userId, :id, :type, :name, :openingHours, :website, :bikeFriendly, :tents, :lon, :lat)
					on conflict (user_id, id) do update set type = excluded.type, name = excluded.name,
					  opening_hours = excluded.opening_hours, website = excluded.website,
					  bike_friendly = excluded.bike_friendly, tents = excluded.tents, lon = excluded.lon, lat = excluded.lat
					where not exists (select from tour where user_id = known.user_id and prepared and (jsonb_exists(pois, known.id)
					  or waypoints @> jsonb_build_array(jsonb_build_object('poiId', known.id))))""")
				.param("userId", userId)
				.param("id", poi.id())
				.param("type", poi.type().name())
				.param("name", poi.name())
				.param("openingHours", poi.openingHours())
				.param("website", poi.website())
				.param("bikeFriendly", poi.bikeFriendly())
				.param("tents", poi.tents())
				.param("lon", poi.lon())
				.param("lat", poi.lat())
				.update();
		}
	}

	public Map<String, RememberedPoi> findByIds(long userId, Collection<String> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return jdbc.sql("""
				select id, type, name, opening_hours, website, bike_friendly, tents, lon, lat
				from poi where user_id = :userId and id in (:ids)""")
			.param("userId", userId)
			.param("ids", ids)
			.query(RememberedPoi.class)
			.list().stream()
			.collect(toMap(RememberedPoi::id, Function.identity()));
	}
}
