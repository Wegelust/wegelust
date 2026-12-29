package de.wegelust.user;

import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;

/** Checks name and password, unless there have been too many failed attempts. */
@Component
class LoginProvider extends DaoAuthenticationProvider {

	private final LoginAttempts attempts;
	private final UserRepository users;

	LoginProvider(UserRepository users, PasswordEncoder encoder, LoginAttempts attempts) {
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
	}

	@Override
	public Authentication authenticate(Authentication authentication) throws AuthenticationException {
		String username = authentication.getName();
		String address = authentication.getDetails() instanceof WebAuthenticationDetails details ? details.getRemoteAddress() : "";
		if (!attempts.start(username, address)) {
			throw new TooManyAttemptsException();
		}
		Authentication result;
		try {
			result = super.authenticate(authentication);
		} catch (AuthenticationException e) {
			if (users.findForLogin(username).filter(SignedInUser::isDemo).isPresent()) {
				attempts.forgetUser(username);
			}
			throw e;
		}
		attempts.succeeded(username, address);
		return result;
	}

	static class TooManyAttemptsException extends AuthenticationException {

		private TooManyAttemptsException() {
			super("Too many attempts");
		}
	}
}
