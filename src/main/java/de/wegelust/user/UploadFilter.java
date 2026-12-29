package de.wegelust.user;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Rejects files of anybody who may not upload any before they are read. The next filters look for a token among the
 * parameters, and for that the server would first write all files to the disk.
 */
class UploadFilter extends OncePerRequestFilter {

	private static final Set<String> UPLOADERS = Set.of("ROLE_ADMIN", "ROLE_USER");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {

		String type = request.getContentType();
		if (type != null && type.strip().toLowerCase(Locale.ROOT).startsWith("multipart/") && !mayUpload()) {
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			return;
		}
		chain.doFilter(request, response);
	}

	private static boolean mayUpload() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		return authentication != null && authentication.getAuthorities().stream()
			.anyMatch(authority -> UPLOADERS.contains(authority.getAuthority()));
	}
}
