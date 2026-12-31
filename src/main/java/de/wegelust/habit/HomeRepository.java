package de.wegelust.habit;

import de.wegelust.geo.Coordinate;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;

/** What users have said about their home. */
@Repository
class HomeRepository {

	private final JdbcClient jdbc;

	HomeRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	HomeChoice find(long userId) {
		return jdbc.sql("select lon, lat, address, rejected_lon, rejected_lat from home where user_id = :userId")
			.param("userId", userId)
			.query((rs, _) -> new HomeChoice(position(rs, "lon", "lat"), rs.getString("address"),
				position(rs, "rejected_lon", "rejected_lat")))
			.optional().orElse(HomeChoice.NONE);
	}

	/** @param rejected see {@link HomeChoice#rejected()}, null to keep the previous one */
	void enter(long userId, Coordinate position, String address, @Nullable Coordinate rejected) {
		jdbc.sql("""
				insert into home (user_id, lon, lat, address, rejected_lon, rejected_lat)
				values (:userId, :lon, :lat, :address, :rejectedLon, :rejectedLat)
				on conflict (user_id) do update set lon = excluded.lon, lat = excluded.lat, address = excluded.address,
					rejected_lon = coalesce(excluded.rejected_lon, home.rejected_lon),
					rejected_lat = coalesce(excluded.rejected_lat, home.rejected_lat)""")
			.param("userId", userId)
			.param("lon", position.lon())
			.param("lat", position.lat())
			.param("address", address)
			.param("rejectedLon", rejected == null ? null : rejected.lon(), Types.DOUBLE)
			.param("rejectedLat", rejected == null ? null : rejected.lat(), Types.DOUBLE)
			.update();
	}

	void reject(long userId, Coordinate position) {
		jdbc.sql("update home set rejected_lon = :lon, rejected_lat = :lat where user_id = :userId")
			.param("userId", userId).param("lon", position.lon()).param("lat", position.lat()).update();
	}

	void remove(long userId) {
		jdbc.sql("delete from home where user_id = :userId").param("userId", userId).update();
	}

	private static @Nullable Coordinate position(ResultSet rs, String lon, String lat) throws SQLException {
		return rs.getObject(lon) == null ? null : new Coordinate(rs.getDouble(lon), rs.getDouble(lat));
	}

	/**
	 * @param entered  null if home is recognized from the rides
	 * @param rejected where the user does not live, although most rides start there
	 */
	record HomeChoice(@Nullable Coordinate entered, @Nullable String address, @Nullable Coordinate rejected) {

		static final HomeChoice NONE = new HomeChoice(null, null, null);
	}
}
