package de.wegelust.user;

import de.wegelust.user.OneTimeLink.Kind;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

@Repository
class OneTimeLinkRepository {

	private static final String COLUMNS = "id, kind, note, role, created_at, expires_at, used_at, user_id";

	private final JdbcClient jdbc;
	private final SecureRandom random = new SecureRandom();

	OneTimeLinkRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Returns the token, which is not stored and can not be found out later. */
	String create(Kind kind, @Nullable String note, @Nullable Role role, @Nullable Long userId, Duration validity) {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		jdbc.sql("""
				insert into one_time_link (token_hash, kind, note, role, expires_at, user_id)
				values (:hash, :kind, :note, :role, :expiresAt, :userId)""")
			.param("hash", hash(token))
			.param("kind", kind.name())
			.param("note", note, Types.VARCHAR)
			.param("role", role == null ? null : role.name(), Types.VARCHAR)
			.param("expiresAt", Instant.now().plus(validity).atOffset(ZoneOffset.UTC))
			.param("userId", userId, Types.BIGINT)
			.update();
		return token;
	}

	/** Only if it can still be used. */
	Optional<OneTimeLink> find(Kind kind, String token) {
		return jdbc.sql("select " + COLUMNS + """
				 from one_time_link
				where token_hash = :hash and kind = :kind and used_at is null and expires_at > now()""")
			.param("hash", hash(token)).param("kind", kind.name()).query(OneTimeLink.class).optional();
	}

	/** The same as {@link #find}, but it works only once, also for requests at the same time. */
	Optional<OneTimeLink> use(Kind kind, String token) {
		return jdbc.sql("""
				update one_time_link set used_at = now()
				where token_hash = :hash and kind = :kind and used_at is null and expires_at > now()
				returning\s""" + COLUMNS)
			.param("hash", hash(token)).param("kind", kind.name()).query(OneTimeLink.class).optional();
	}

	void setUser(long id, long userId) {
		jdbc.sql("update one_time_link set user_id = :userId where id = :id").param("id", id).param("userId", userId).update();
	}

	/** Those that have not been used, the newest first. */
	List<OneTimeLink> findOpenInvitations() {
		return jdbc.sql("select " + COLUMNS + " from one_time_link where kind = 'INVITATION' and used_at is null order by created_at desc")
			.query(OneTimeLink.class).list();
	}

	/** Those that have led to an account. */
	List<OneTimeLink> findUsedInvitations() {
		return jdbc.sql("select " + COLUMNS + " from one_time_link where kind = 'INVITATION' and user_id is not null")
			.query(OneTimeLink.class).list();
	}

	void revokeInvitation(long id) {
		jdbc.sql("delete from one_time_link where id = :id and kind = 'INVITATION' and used_at is null").param("id", id).update();
	}

	/** The notes tell who has been invited, nobody needs them for long. */
	void deleteExpired(Duration since) {
		jdbc.sql("delete from one_time_link where used_at is null and expires_at < :limit")
			.param("limit", Instant.now().minus(since).atOffset(ZoneOffset.UTC)).update();
	}

	/** Of the first admin, or of a user who asks for another one. */
	void revokeOpen(Kind kind, @Nullable Long userId) {
		jdbc.sql("""
				delete from one_time_link where kind = :kind and used_at is null
				  and (user_id = :userId or cast(:userId as bigint) is null and role = 'ADMIN' and note = :note)""")
			.param("kind", kind.name()).param("userId", userId, Types.BIGINT).param("note", FirstAdmin.NOTE).update();
	}

	static byte[] hash(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
