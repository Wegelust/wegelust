package de.wegelust.recording;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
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

	public Optional<Known> find(long userId, Source source, String id) {
		return jdbc.sql("""
				select external_id, recording_id, content_hash from recording_source
				where user_id = :userId and source = :source and external_id = :id""")
			.param("userId", userId).param("source", source.name()).param("id", id).query(Known.class).optional();
	}

	public List<Known> findAll(long userId, Source source) {
		return jdbc.sql("select external_id, recording_id, content_hash from recording_source where user_id = :userId and source = :source")
			.param("userId", userId).param("source", source.name()).query(Known.class).list();
	}

	/**
	 * For services where a ride can change later.
	 *
	 * @param hash of the line in the file, which may differ from that of the recording if another device has recorded it as well
	 */
	public void remember(long userId, Source source, String id, long recordingId, String hash) {
		jdbc.sql("""
				insert into recording_source (user_id, source, external_id, recording_id, content_hash)
				values (:userId, :source, :id, (select id from recording where user_id = :userId and id = :recordingId), :hash)
				on conflict (user_id, source, external_id) do update
				  set recording_id = excluded.recording_id, content_hash = excluded.content_hash""")
			.param("userId", userId).param("source", source.name()).param("id", id).param("recordingId", recordingId)
			.param("hash", hash).update();
	}

	public enum Source {
		GARMIN, APPLE_HEALTH, KOMOOT
	}

	/**
	 * @param recordingId null if it has been deleted here
	 * @param contentHash null if the service does not change rides
	 */
	public record Known(String externalId, @Nullable Long recordingId, @Nullable String contentHash) {
	}
}
