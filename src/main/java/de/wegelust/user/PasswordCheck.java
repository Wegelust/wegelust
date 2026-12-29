package de.wegelust.user;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Service;

/** Asks for the password again before something important, because somebody else may use an open browser. */
@Service
public class PasswordCheck {

	private final LoginProvider provider;

	PasswordCheck(LoginProvider provider) {
		this.provider = provider;
	}

	/** Failed attempts count like those to sign in. */
	public void check(SignedInUser user, String password, HttpServletRequest request) {
		UsernamePasswordAuthenticationToken attempt = UsernamePasswordAuthenticationToken.unauthenticated(user.getUsername(), password);
		attempt.setDetails(new WebAuthenticationDetails(request));
		try {
			provider.authenticate(attempt);
		} catch (LoginProvider.TooManyAttemptsException e) {
			throw new AccountException("Zu viele Versuche. Bitte warte eine Viertelstunde.");
		} catch (AuthenticationException e) {
			throw new AccountException("Dein Passwort stimmt nicht.");
		}
	}
}
