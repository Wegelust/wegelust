package de.wegelust.user;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The sessions in the tables of Spring Session. */
@Repository
class UserSessions {

	private final JdbcClient jdbc;

	UserSessions(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @param except id of a session that continues, null for none */
	void end(String username, @Nullable String except) {
		jdbc.sql("delete from spring_session where principal_name = :username and session_id <> :except")
			.param("username", username).param("except", except == null ? "" : except).update();
	}
}
