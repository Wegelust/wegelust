package de.wegelust.garmin;

import de.wegelust.recording.RecordingSources.Source;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.LocalDate;
import java.util.Optional;

@Repository
class GarminRepository {

	private final JdbcClient jdbc;

	GarminRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** A fetch that has ended early counts as well, if it got at least one ride with this key. */
	Optional<GarminAccount> findAccount(long userId) {
		return jdbc.sql("""
				select expires_on, created_at, greatest(last_fetched_at, (
					select max(source.created_at) from recording_source source
					where source.user_id = account.user_id and source.source = :source and source.created_at >= account.created_at
				)) as last_fetched_at
				from garmin_account account where user_id = :userId""")
			.param("userId", userId).param("source", Source.GARMIN.name()).query(GarminAccount.class).optional();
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
}
