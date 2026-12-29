package de.wegelust.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** As long as there is no admin, the log contains a link to become one. */
@Component
class FirstAdmin {

	static final String NOTE = "Erster Admin, Link aus dem Log";

	private static final Logger LOG = LoggerFactory.getLogger(FirstAdmin.class);

	private final UserRepository users;
	private final AccountService accounts;

	FirstAdmin(UserRepository users, AccountService accounts) {
		this.users = users;
		this.accounts = accounts;
	}

	@EventListener(ApplicationReadyEvent.class)
	void invite() {
		if (!users.existsAdmin()) {
			LOG.warn("There is no admin yet. Create the account with this link: {}", accounts.inviteFirstAdmin());
		}
	}
}
