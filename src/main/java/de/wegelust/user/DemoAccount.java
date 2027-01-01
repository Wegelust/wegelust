package de.wegelust.user;

import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** The account many people share. Its name and password come from the configuration, there is at most one. */
@Service
public class DemoAccount {

	private static final Logger LOG = LoggerFactory.getLogger(DemoAccount.class);

	private final UserRepository users;
	private final UserSessions sessions;
	private final PasswordEncoder encoder;

	DemoAccount(UserRepository users, UserSessions sessions, PasswordEncoder encoder) {
		this.users = users;
		this.sessions = sessions;
		this.encoder = encoder;
	}

	/** Returns the id if the account is new. An existing one gets the password, but stays locked if it is. */
	@Transactional
	public Optional<Long> create(String username, String password) {
		if (!AccountService.USERNAME.matcher(username).matches()
			|| password.getBytes(StandardCharsets.UTF_8).length > AccountService.MAX_PASSWORD_BYTES) {
			LOG.error("There is no demo user, because the configured name is not valid or the password is longer than {} bytes",
				AccountService.MAX_PASSWORD_BYTES);
			remove();
			return Optional.empty();
		}
		Optional<User> existing = users.findDemo();
		if (existing.isPresent() && existing.get().username().equals(username)) {
			SignedInUser demo = users.findForLogin(username).orElseThrow();
			if (!encoder.matches(password, demo.getPassword())) {
				users.setPassword(demo.id(), encoder.encode(password));
				sessions.end(username, null);
			}
			return Optional.empty();
		}
		remove();
		if (users.findByName(username).isPresent()) {
			LOG.error("The name of the demo user belongs to somebody else, so there is none: {}", username);
			return Optional.empty();
		}
		return Optional.of(users.insert(username, encoder.encode(password), Role.DEMO));
	}

	/** Whether visitors can use it. An admin can lock it. */
	public boolean isAvailable() {
		return users.findDemo().filter(demo -> !demo.locked()).isPresent();
	}

	public Optional<Long> find() {
		return users.findDemo().map(User::id);
	}

	@Transactional
	public void remove() {
		users.findDemo().ifPresent(demo -> {
			users.delete(demo.id());
			sessions.end(demo.username(), null);
		});
	}
}
