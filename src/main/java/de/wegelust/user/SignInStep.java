package de.wegelust.user;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Collection;
import java.util.List;

/**
 * What is left to do after the password has been checked. Until then, the session has this authority instead of the role
 * of the user, so it can not do anything else.
 */
enum SignInStep {

	PASSKEY("/anmelden/passkey"),
	/** An admin needs a second factor, but does not have one yet. */
	PASSKEY_SETUP("/anmelden/einrichten");

	private final String path;

	SignInStep(String path) {
		this.path = path;
	}

	String authority() {
		return "STEP_" + this;
	}

	String path() {
		return path;
	}

	Collection<GrantedAuthority> authorities() {
		return List.of(new SimpleGrantedAuthority(authority()));
	}

	boolean isNextFor(Authentication authentication) {
		return authentication != null
			&& authentication.getAuthorities().stream().anyMatch(authority -> authority().equals(authority.getAuthority()));
	}
}
