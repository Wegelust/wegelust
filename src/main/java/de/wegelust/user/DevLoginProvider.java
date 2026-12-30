package de.wegelust.user;

import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** The same as the usual one, except that the admin of {@link DevAccounts} needs no passkey. */
@Component
@Profile("dev")
class DevLoginProvider extends LoginProvider {

	DevLoginProvider(UserRepository users, PasswordEncoder encoder, LoginAttempts attempts, Passkeys passkeys) {
		super(users, encoder, attempts, passkeys);
	}

	@Override
	boolean needsPasskey(SignedInUser user) {
		return super.needsPasskey(user) && !user.getUsername().equals(DevAccounts.ADMIN);
	}
}
