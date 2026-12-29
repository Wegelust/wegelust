package de.wegelust.user;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
public class UserRepository {

	private static final String COLUMNS = "id, username, role, locked, created_at, last_login_at";

	static final int MAX_NAME_LENGTH = 50;

	private final JdbcClient jdbc;

	UserRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Creates the user together with their settings, which are the defaults.
	 *
	 * @throws DuplicateKeyException if the name is taken, upper and lower case do not matter
	 */
	@Transactional
	public long insert(String username, String passwordHash, Role role) {
		long id = jdbc.sql("""
				insert into app_user (username, password_hash, role) values (:username, :passwordHash, :role)
				returning id""")
			.param("username", username)
			.param("passwordHash", passwordHash)
			.param("role", role.name())
			.query(Long.class).single();
		jdbc.sql("insert into settings (user_id) values (:id)").param("id", id).update();
		jdbc.sql("insert into trip_form (user_id) values (:id)").param("id", id).update();
		return id;
	}

	public List<User> findAll() {
		return jdbc.sql("select " + COLUMNS + " from app_user order by lower(username)").query(User.class).list();
	}

	public Optional<User> findById(long id) {
		return jdbc.sql("select " + COLUMNS + " from app_user where id = :id").param("id", id).query(User.class).optional();
	}

	/** Upper and lower case do not matter. */
	Optional<SignedInUser> findForLogin(String username) {
		// PostgreSQL would reject a zero byte with an error
		if (username.length() > MAX_NAME_LENGTH || username.chars().anyMatch(Character::isISOControl)) {
			return Optional.empty();
		}
		return jdbc.sql("select id, username, role, locked, password_hash, password_changed_at from app_user where lower(username) = lower(:username)")
			.param("username", username)
			.query((row, _) -> new SignedInUser(row.getLong("id"), row.getString("username"), Role.valueOf(row.getString("role")),
				row.getBoolean("locked"), row.getString("password_hash"),
				row.getObject("password_changed_at", OffsetDateTime.class).toInstant()))
			.optional();
	}

	/** Whether the account still is as it was when the user signed in. */
	boolean maySignedInContinue(long id, Instant passwordChangedAt) {
		return jdbc.sql("""
				select exists (select from app_user where id = :id and not locked and password_changed_at = :passwordChangedAt)""")
			.param("id", id).param("passwordChangedAt", passwordChangedAt.atOffset(ZoneOffset.UTC)).query(Boolean.class).single();
	}

	/** As it is written in the database. */
	Optional<User> findByName(String username) {
		return jdbc.sql("select " + COLUMNS + " from app_user where lower(username) = lower(:username)")
			.param("username", username).query(User.class).optional();
	}

	Optional<User> findDemo() {
		return jdbc.sql("select " + COLUMNS + " from app_user where role = 'DEMO'").query(User.class).optional();
	}

	boolean existsAdmin() {
		return jdbc.sql("select exists (select from app_user where role = 'ADMIN')").query(Boolean.class).single();
	}

	/** Whether there is another admin who can sign in. Until the end of the transaction nobody else can lock or delete them. */
	boolean existsOtherAdmin(long id) {
		return jdbc.sql("select id from app_user where role = 'ADMIN' and not locked order by id for update")
			.query(Long.class).list().stream().anyMatch(admin -> admin != id);
	}

	void setPassword(long id, String passwordHash) {
		jdbc.sql("update app_user set password_hash = :passwordHash, password_changed_at = now() where id = :id")
			.param("id", id).param("passwordHash", passwordHash).update();
	}

	void setLocked(long id, boolean locked) {
		jdbc.sql("update app_user set locked = :locked where id = :id").param("id", id).param("locked", locked).update();
	}

	/** Together with everything that belongs to them. Only shared highlights stay, without anything that tells about the user. */
	@Transactional
	public void delete(long id) {
		jdbc.sql("""
				update picture set user_id = null, title = null, lon = null, lat = null, taken_at = null
				where highlight_id in (select id from highlight where user_id = :id and visibility = 'PUBLIC')""")
			.param("id", id).update();
		jdbc.sql("update highlight set user_id = null, import_key = null where user_id = :id and visibility = 'PUBLIC'")
			.param("id", id).update();
		jdbc.sql("delete from app_user where id = :id").param("id", id).update();
	}

	void loggedIn(long id) {
		jdbc.sql("update app_user set last_login_at = now() where id = :id").param("id", id).update();
	}
}
