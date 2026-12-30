package de.wegelust.user;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** An admin and a normal user for development. The login page has a button for each, and this admin needs no passkey. */
@Component
@Profile("dev")
public class DevAccounts {

	static final String ADMIN = "admin";
	static final String USER = "user";
	/** No secret, the login page contains it. */
	static final String PASSWORD = "wegelust-testen";

	private static final List<Account> ALL = List.of(
		new Account(ADMIN, PASSWORD, Role.ADMIN, "Als Admin anmelden"),
		new Account(USER, PASSWORD, Role.USER, "Als Nutzer anmelden"));

	private final UserRepository users;
	private final PasswordEncoder encoder;

	DevAccounts(UserRepository users, PasswordEncoder encoder) {
		this.users = users;
		this.encoder = encoder;
	}

	/** Before the first admin is invited, which is not necessary then. */
	@EventListener(ApplicationReadyEvent.class)
	@Order(Ordered.HIGHEST_PRECEDENCE)
	@Transactional
	public void create() {
		for (Account account : ALL) {
			Optional<SignedInUser> existing = users.findForLogin(account.username());
			if (existing.isEmpty()) {
				users.insert(account.username(), encoder.encode(account.password()), account.role());
			} else if (!encoder.matches(account.password(), existing.get().getPassword())) {
				users.setPassword(existing.get().id(), encoder.encode(account.password()));
			}
		}
	}

	public List<Account> all() {
		return ALL;
	}

	boolean needsNoPasskey(SignedInUser user) {
		return user.getUsername().equals(ADMIN);
	}

	/** @param label of the button on the login page */
	public record Account(String username, String password, Role role, String label) {
	}
}
