package de.wegelust.user;

import de.wegelust.usage.Usage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.savedrequest.CookieRequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collection;

/** The last step of signing in. */
@Component
public class SignIn {

	/** Without any request for so long. Everybody can start another one at once, and most visitors only come once. */
	static final Duration DEMO_SESSION = Duration.ofHours(4);

	private final UserRepository users;
	private final Usage usage;
	private final CookieRequestCache requested;
	private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

	SignIn(UserRepository users, CookieRequestCache requested, Usage usage) {
		this.users = users;
		this.usage = usage;
		this.requested = requested;
	}

	static Authentication withAuthorities(SignedInUser user, Collection<? extends GrantedAuthority> authorities, @Nullable Object details) {
		UsernamePasswordAuthenticationToken result = UsernamePasswordAuthenticationToken.authenticated(user, null, authorities);
		result.setDetails(details);
		return result;
	}

	/** After everything has been checked. The user now has their role. */
	void complete(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
		SignedInUser user = (SignedInUser) authentication.getPrincipal();
		// whoever knew the session before must not get more rights with it
		request.changeSessionId();
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(withAuthorities(user, user.getAuthorities(), authentication.getDetails()));
		SecurityContextHolder.setContext(context);
		contexts.saveContext(context, request, response);
		signedIn(request, user);
	}

	/** Whatever way somebody has signed in. */
	void signedIn(HttpServletRequest request, SignedInUser user) {
		if (user.isDemo()) {
			request.getSession().setMaxInactiveInterval((int) DEMO_SESSION.toSeconds());
		}
		users.loggedIn(user.id());
		usage.signedIn(user.isDemo());
	}

	/** Everybody may use the shared account, without its password. Returns false if there is none, or if it is locked. */
	public boolean toDemo(HttpServletRequest request, HttpServletResponse response) {
		SignedInUser demo = users.findDemo().flatMap(user -> users.findForLogin(user.username())).orElse(null);
		if (demo == null || !demo.isAccountNonLocked()) {
			return false;
		}
		demo.eraseCredentials();
		// maybe of somebody who has not finished signing in
		HttpSession previous = request.getSession(false);
		if (previous != null) {
			previous.invalidate();
		}
		request.getSession();
		complete(request, response, withAuthorities(demo, demo.getAuthorities(), new WebAuthenticationDetails(request)));
		return true;
	}

	/** The session goes on with the new password, which the user has just chosen. */
	public void passwordChanged(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
		SignedInUser user = users.findForLogin(authentication.getName()).orElseThrow();
		user.eraseCredentials();
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(withAuthorities(user, authentication.getAuthorities(), authentication.getDetails()));
		SecurityContextHolder.setContext(context);
		contexts.saveContext(context, request, response);
	}

	/** The page that has been asked for before signing in. */
	String destination(HttpServletRequest request, HttpServletResponse response) {
		SavedRequest saved = requested.getRequest(request, response);
		requested.removeRequest(request, response);
		return saved == null ? request.getContextPath() + "/" : saved.getRedirectUrl();
	}
}
