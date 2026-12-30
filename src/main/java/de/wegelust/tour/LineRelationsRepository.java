package de.wegelust.tour;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class LineRelationsRepository {

	/** Has to be increased when lines are compared in another way. */
	private static final int VERSION = 1;

	private final JdbcClient jdbc;
	private final JsonMapper mapper;

	LineRelationsRepository(JdbcClient jdbc, JsonMapper mapper) {
		this.jdbc = jdbc;
		this.mapper = mapper;
	}

	/** Those of the last calculation, lines may have changed since then. */
	LineRelations find(long userId) {
		return jdbc.sql("select content from line_relations where user_id = :userId and version = :version")
			.param("userId", userId)
			.param("version", VERSION)
			.query((rs, _) -> mapper.readValue(rs.getString("content"), LineRelations.class))
			.optional()
			.orElse(LineRelations.NONE);
	}

	/** Does nothing if the user has been deleted in the meantime. */
	void save(long userId, LineRelations relations) {
		jdbc.sql("""
				insert into line_relations (user_id, version, content)
				select id, :version, :content::jsonb from app_user where id = :userId
				on conflict (user_id) do update set version = excluded.version, content = excluded.content""")
			.param("userId", userId)
			.param("version", VERSION)
			.param("content", mapper.writeValueAsString(relations))
			.update();
	}
}
