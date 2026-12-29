package de.wegelust.gpx;

import de.wegelust.WegelustProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Limits how much space the tours, rides and pictures of a user need in the database. */
@Repository
public class StorageUsage {

	/** All lines of a user are compared with each other in memory. */
	private static final double MAX_METERS = 200_000_000;

	private final JdbcClient jdbc;
	private final long limit;

	StorageUsage(JdbcClient jdbc, WegelustProperties properties) {
		this.jdbc = jdbc;
		this.limit = properties.users().storageLimit().toBytes();
	}

	/** The size of single columns, because that of a whole row would have to read all of its content. */
	private long bytes(long userId) {
		return jdbc.sql("""
				select (select coalesce(sum(200 + pg_column_size(name) + coalesce(pg_column_size(gpx), 0) + coalesce(pg_column_size(fit), 0) + pg_column_size(coordinates)
				         + coalesce(pg_column_size(times), 0)), 0) from recording where user_id = :userId)
				     + (select coalesce(sum(200 + pg_column_size(name) + pg_column_size(coordinates) + pg_column_size(waypoints)
				         + pg_column_size(pois)), 0) from tour where user_id = :userId)
				     + (select coalesce(sum(pg_column_size(p.*)), 0) from poi p where user_id = :userId)
				     + (select coalesce(sum(pg_column_size(h.*)), 0) from highlight h where user_id = :userId)
				     + (select coalesce(sum(200 + coalesce(pg_column_size(content), 0) + coalesce(pg_column_size(thumbnail), 0)), 0)
				        from picture where user_id = :userId)""")
			.param("userId", userId).query(Long.class).single();
	}

	/** Whether there is space for so many bytes more. */
	public boolean fits(long userId, long bytes) {
		return bytes(userId) + bytes <= limit && meters(userId) <= MAX_METERS;
	}

	private double meters(long userId) {
		return jdbc.sql("""
				select (select coalesce(sum(distance_meters), 0) from recording where user_id = :userId)
				     + (select coalesce(sum(distance_meters), 0) from tour where user_id = :userId)""")
			.param("userId", userId).query(Double.class).single();
	}

	/** @throws StorageFullException if nothing more can be stored */
	public void check(long userId) {
		if (!fits(userId, 0)) {
			throw new StorageFullException();
		}
	}
}
