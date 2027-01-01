package de.wegelust.user;

import de.wegelust.usage.Usage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.savedrequest.CookieRequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.stereotype.Component;

import java.util.Collection;

/** The last step of signing in. */
@Component
public class SignIn {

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

	/** After the passkey has been checked. The user now has their role. */
	void complete(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
		SignedInUser user = (SignedInUser) authentication.getPrincipal();
		// whoever knew the session before must not get more rights with it
		request.changeSessionId();
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(withAuthorities(user, user.getAuthorities(), authentication.getDetails()));
		SecurityContextHolder.setContext(context);
		contexts.saveContext(context, request, response);
		users.loggedIn(user.id());
		usage.signedIn(user.isDemo());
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
