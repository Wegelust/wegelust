package de.wegelust.user;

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
		return jdbc.sql("select id, username, role, locked, password_hash from app_user where lower(username) = lower(:username)")
			.param("username", username)
			.query((row, _) -> new SignedInUser(row.getLong("id"), row.getString("username"), Role.valueOf(row.getString("role")),
				row.getBoolean("locked"), row.getString("password_hash")))
			.optional();
	}

	void loggedIn(long id) {
		jdbc.sql("update app_user set last_login_at = now() where id = :id").param("id", id).update();
	}
}
