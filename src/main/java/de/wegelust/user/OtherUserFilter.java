package de.wegelust.user;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * The scripts send whose page they belong to. If somebody else has signed in since then in another tab, the page must
 * not write into their account.
 */
class OtherUserFilter extends OncePerRequestFilter {

	static final String HEADER = "X-User";

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {

		String expected = request.getHeader(HEADER);
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (expected != null && authentication != null && authentication.getPrincipal() instanceof SignedInUser user
			&& !expected.equals(String.valueOf(user.id()))) {
			response.setStatus(HttpServletResponse.SC_PRECONDITION_FAILED);
			return;
		}
		chain.doFilter(request, response);
	}
}
