package de.wegelust.user;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

/** With such a token an app can send rides without the password of the user. */
@Repository
public class UploadTokens {

	private final JdbcClient jdbc;
	private final SecureRandom random = new SecureRandom();

	UploadTokens(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Returns the token, which is not stored and can not be found out later. An older one is no longer valid. */
	public String create(long userId) {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		jdbc.sql("""
				insert into upload_token (user_id, token_hash) values (:userId, :hash)
				on conflict (user_id) do update set token_hash = :hash, last_used_at = null, created_at = now()""")
			.param("userId", userId).param("hash", OneTimeLinkRepository.hash(token)).update();
		return token;
	}

	public Optional<UploadToken> find(long userId) {
		return jdbc.sql("select created_at, last_used_at from upload_token where user_id = :userId")
			.param("userId", userId).query(UploadToken.class).optional();
	}

	public void revoke(long userId) {
		jdbc.sql("delete from upload_token where user_id = :userId").param("userId", userId).update();
	}

	/** To whom the token belongs, unless they have been locked. */
	Optional<SignedInUser> use(String token) {
		return jdbc.sql("""
				update upload_token set last_used_at = now()
				from app_user
				where token_hash = :hash and app_user.id = user_id and not locked and role <> 'DEMO'
				returning app_user.id, username, role""")
			.param("hash", OneTimeLinkRepository.hash(token))
			.query((row, _) -> new SignedInUser(row.getLong("id"), row.getString("username"), Role.valueOf(row.getString("role")), false, null))
			.optional();
	}
}
