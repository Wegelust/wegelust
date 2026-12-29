package de.wegelust.recording;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.HashSet;
import java.util.Set;

/** Remembers which rides of other services have already been here, also after they have been deleted. */
@Repository
public class RecordingSources {

	private final JdbcClient jdbc;

	RecordingSources(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** The ids that the service has given to the rides. */
	public Set<String> findIds(long userId, Source source) {
		return new HashSet<>(jdbc.sql("select external_id from recording_source where user_id = :userId and source = :source")
			.param("userId", userId).param("source", source.name()).query(String.class).list());
	}

	/** @param recordingId null if there is none, and there should not be one the next time either */
	public void remember(long userId, Source source, String id, @Nullable Long recordingId) {
		jdbc.sql("""
				insert into recording_source (user_id, source, external_id, recording_id)
				values (:userId, :source, :id, (select id from recording where user_id = :userId and id = :recordingId))
				on conflict do nothing""")
			.param("userId", userId).param("source", source.name()).param("id", id)
			.param("recordingId", recordingId, Types.BIGINT).update();
	}

	public enum Source {
		GARMIN, APPLE_HEALTH
	}
}
