package de.wegelust.poi;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;

import static java.util.stream.Collectors.toMap;

/** The places tours refer to. Each is stored once for a user, so all their tours have the same information about it. */
@Repository
public class PoiRepository {

	private final JdbcClient jdbc;

	PoiRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Places that are already known are updated, for all tours of the user. */
	public void save(long userId, Collection<RememberedPoi> pois) {
		for (RememberedPoi poi : pois) {
			jdbc.sql("""
					insert into poi (user_id, id, type, name, opening_hours, website, lon, lat)
					values (:userId, :id, :type, :name, :openingHours, :website, :lon, :lat)
					on conflict (user_id, id) do update set type = excluded.type, name = excluded.name,
					  opening_hours = excluded.opening_hours, website = excluded.website, lon = excluded.lon,
					  lat = excluded.lat""")
				.param("userId", userId)
				.param("id", poi.id())
				.param("type", poi.type().name())
				.param("name", poi.name())
				.param("openingHours", poi.openingHours())
				.param("website", poi.website())
				.param("lon", poi.lon())
				.param("lat", poi.lat())
				.update();
		}
	}

	public Map<String, RememberedPoi> findByIds(long userId, Collection<String> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return jdbc.sql("select id, type, name, opening_hours, website, lon, lat from poi where user_id = :userId and id in (:ids)")
			.param("userId", userId)
			.param("ids", ids)
			.query(RememberedPoi.class)
			.list().stream()
			.collect(toMap(RememberedPoi::id, Function.identity()));
	}
}
