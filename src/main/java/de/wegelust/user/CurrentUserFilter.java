package de.wegelust.user;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Signs out whoever has been locked or deleted, or whose password has changed. Usually their sessions are gone already, but
 * one that was just being created at that moment is not.
 */
class CurrentUserFilter extends OncePerRequestFilter {

	private final UserRepository users;

	CurrentUserFilter(UserRepository users) {
		this.users = users;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {

		if (!RequestLimit.STATIC.matcher(request.getRequestURI()).matches()) {
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			if (authentication != null && authentication.getPrincipal() instanceof SignedInUser user && user.passwordChangedAt() != null
				&& !users.maySignedInContinue(user.id(), user.passwordChangedAt())) {
				SecurityContextHolder.clearContext();
				HttpSession session = request.getSession(false);
				if (session != null) {
					session.invalidate();
				}
			}
		}
		chain.doFilter(request, response);
	}
}
