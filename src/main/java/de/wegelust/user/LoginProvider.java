package de.wegelust.user;

import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Optional;

/** Checks name and password, unless there have been too many failed attempts. */
@Component
// Spring Security uses none if there are two
@Profile("!dev")
class LoginProvider extends DaoAuthenticationProvider {

	private final LoginAttempts attempts;
	private final UserRepository users;
	private final Passkeys passkeys;

	LoginProvider(UserRepository users, PasswordEncoder encoder, LoginAttempts attempts, Passkeys passkeys) {
		super(username -> users.findForLogin(username).orElseThrow(() -> new UsernameNotFoundException("Unknown user")));
		setPasswordEncoder(encoder);
		// Otherwise a locked account could be told from a wrong password without knowing it.
		setPreAuthenticationChecks(_ -> {
		});
		setPostAuthenticationChecks(user -> {
			if (!user.isAccountNonLocked()) {
				throw new LockedException("Locked");
			}
		});
		this.attempts = attempts;
		this.users = users;
		this.passkeys = passkeys;
	}

	@Override
	public Authentication authenticate(Authentication authentication) throws AuthenticationException {
		String username = authentication.getName();
		String address = authentication.getDetails() instanceof WebAuthenticationDetails details ? details.getRemoteAddress() : "";
		Optional<SignedInUser> user = users.findForLogin(username);
		// as in the database, which knows other rules for upper and lower case than Java
		String name = user.map(SignedInUser::getUsername).orElse(username);
		if (!attempts.start(name, address)) {
			throw new TooManyAttemptsException();
		}
		Authentication result;
		try {
			result = super.authenticate(authentication);
		} catch (AuthenticationException e) {
			if (user.filter(SignedInUser::isDemo).isPresent()) {
				attempts.forgetUser(name);
			}
			throw e;
		}
		attempts.succeeded(name, address);
		return result;
	}

	/** The password alone is not enough for an admin, and for everybody who has a passkey. */
	@Override
	protected Authentication createSuccessAuthentication(Object principal, Authentication authentication, UserDetails details) {
		SignedInUser user = (SignedInUser) details;
		Collection<? extends GrantedAuthority> authorities = passkeys.exist(user.getUsername()) ? SignInStep.PASSKEY.authorities()
			: needsPasskey(user) ? SignInStep.PASSKEY_SETUP.authorities() : user.getAuthorities();
		return SignIn.withAuthorities(user, authorities, authentication.getDetails());
	}

	/** Whether somebody without a passkey has to set one up before going on. */
	boolean needsPasskey(SignedInUser user) {
		return user.isAdmin();
	}

	static class TooManyAttemptsException extends AuthenticationException {

		private TooManyAttemptsException() {
			super("Too many attempts");
		}
	}
}
