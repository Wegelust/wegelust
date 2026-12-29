package de.wegelust.garmin;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

@Repository
class GarminRepository {

	private static final String SOURCE = "GARMIN";

	private final JdbcClient jdbc;

	GarminRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Optional<GarminAccount> findAccount(long userId) {
		return jdbc.sql("select expires_on, last_fetched_at, created_at from garmin_account where user_id = :userId")
			.param("userId", userId).query(GarminAccount.class).optional();
	}

	Optional<byte[]> findKey(long userId) {
		return jdbc.sql("select api_key from garmin_account where user_id = :userId")
			.param("userId", userId).query((rs, _) -> rs.getBytes(1)).optional();
	}

	void saveKey(long userId, byte[] encryptedKey, @Nullable LocalDate expiresOn) {
		jdbc.sql("""
				insert into garmin_account (user_id, api_key, expires_on) values (:userId, :key, :expiresOn)
				on conflict (user_id) do update set api_key = :key, expires_on = :expiresOn, created_at = now()""")
			.param("userId", userId).param("key", encryptedKey).param("expiresOn", expiresOn, Types.DATE).update();
	}

	/** What has been imported stays known, so that it is not imported again with another key. */
	void removeKey(long userId) {
		jdbc.sql("delete from garmin_account where user_id = :userId").param("userId", userId).update();
	}

	void fetched(long userId) {
		jdbc.sql("update garmin_account set last_fetched_at = now() where user_id = :userId").param("userId", userId).update();
	}

	/** Also those that have been deleted in Wegelust. */
	Set<Long> findKnownIds(long userId) {
		return new HashSet<>(jdbc.sql("select external_id::bigint from recording_source where user_id = :userId and source = :source")
			.param("userId", userId).param("source", SOURCE).query(Long.class).list());
	}

	/** @param recordingId null if there is none, and there should not be one the next time either */
	void remember(long userId, long id, @Nullable Long recordingId) {
		jdbc.sql("""
				insert into recording_source (user_id, source, external_id, recording_id)
				values (:userId, :source, :id, (select id from recording where user_id = :userId and id = :recordingId))
				on conflict do nothing""")
			.param("userId", userId).param("source", SOURCE).param("id", String.valueOf(id))
			.param("recordingId", recordingId, Types.BIGINT).update();
	}
}
