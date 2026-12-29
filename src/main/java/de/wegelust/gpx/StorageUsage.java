package de.wegelust.gpx;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tells how much space the tours and rides of a user need in the database. */
@Repository
class StorageUsage {

	private final JdbcClient jdbc;

	StorageUsage(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	long bytes(long userId) {
		return jdbc.sql("""
				select (select coalesce(sum(pg_column_size(r.*)), 0) from recording r where user_id = :userId)
				     + (select coalesce(sum(pg_column_size(t.*)), 0) from tour t where user_id = :userId)""")
			.param("userId", userId).query(Long.class).single();
	}
}
