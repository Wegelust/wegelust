package de.wegelust.achievement;

import de.wegelust.achievement.Achievements.Mountain;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Keeps what has been calculated, because it is read far more often than rides are added. */
@Repository
class AchievementRepository {

	/** Has to be increased when something else is calculated from the same rides. */
	private static final int VERSION = 1;
	/** Changes with each ride that is added, replaced or removed, but not with names and bikes. */
	private static final String RIDES = "'" + VERSION + "-' || coalesce(md5(string_agg(id || ':' || content_hash, ',' order by id)), '')";

	private final JdbcClient jdbc;
	private final JsonMapper mapper;

	AchievementRepository(JdbcClient jdbc, JsonMapper mapper) {
		this.jdbc = jdbc;
		this.mapper = mapper;
	}

	/** Identifies the rides that a user has now. */
	String rides(long userId) {
		return jdbc.sql("select " + RIDES + " from recording where user_id = :userId")
			.param("userId", userId).query(String.class).single();
	}

	Optional<Stored> find(long userId) {
		return jdbc.sql("select rides, content from achievements where user_id = :userId")
			.param("userId", userId)
			.query((rs, _) -> new Stored(rs.getString("rides"), mapper.readValue(rs.getString("content"), Calculation.class)))
			.optional();
	}

	/** Does nothing if the user has been deleted in the meantime. */
	void save(long userId, Stored stored) {
		jdbc.sql("""
				insert into achievements (user_id, rides, content)
				select id, :rides, :content::jsonb from app_user where id = :userId
				on conflict (user_id) do update set rides = excluded.rides, content = excluded.content""")
			.param("userId", userId)
			.param("rides", stored.rides())
			.param("content", mapper.writeValueAsString(stored.calculation()))
			.update();
	}

	/** The users whose rides have changed since the last calculation. */
	List<Long> findOutdated() {
		return jdbc.sql("select user_id from (select user_id, " + RIDES + " as rides from recording group by user_id) now"
				+ " left join achievements using (user_id) where achievements.rides is distinct from now.rides order by user_id")
			.query(Long.class).list();
	}

	/** @param rides identifies those it was calculated from */
	record Stored(String rides, Calculation calculation) {
	}

	/** @param newMeters by the id of the ride, length of the ways that were new */
	record Calculation(List<Mountain> mountains, Map<Long, Double> newMeters) {
	}
}
