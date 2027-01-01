package de.wegelust.web;

import de.wegelust.WegelustProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tells the browser to run only the scripts of Wegelust, and to connect only to the services for the maps. The import map
 * is the only script inside of a page, it is allowed with a number that is different for each answer.
 */
@Component
class ContentSecurityPolicy extends OncePerRequestFilter {

	/** Templates read the number from this attribute. */
	private static final String NONCE = "nonce";

	private final SecureRandom random = new SecureRandom();
	private final String mapServices;

	ContentSecurityPolicy(WegelustProperties properties) {
		WegelustProperties.Map map = properties.map();
		this.mapServices = Stream.of(map.styleUrl().toString(), map.satelliteUrl(), map.satelliteKeyUrl(),
				map.cycleRoutesEnabled() ? map.cycleRoutesUrl() : null, map.terrainUrl())
			.filter(Objects::nonNull)
			.map(ContentSecurityPolicy::origin).distinct().collect(Collectors.joining(" "));
	}

	/** The rest of the address contains placeholders. */
	private static String origin(String url) {
		URI uri = URI.create(url.replaceAll("[{?].*", ""));
		return uri.getScheme() + "://" + uri.getRawAuthority();
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {

		byte[] bytes = new byte[16];
		random.nextBytes(bytes);
		String nonce = Base64.getEncoder().encodeToString(bytes);
		request.setAttribute(NONCE, nonce);
		response.setHeader("Content-Security-Policy", String.join("; ",
			"default-src 'self'",
			"script-src 'self' 'nonce-" + nonce + "'",
			// attributes only, for widths and colors that depend on the data
			"style-src 'self'", "style-src-attr 'unsafe-inline'",
			"img-src 'self' data: blob: " + mapServices,
			"connect-src 'self' " + mapServices,
			// the map calculates in the background
			"worker-src 'self' blob:",
			"object-src 'none'", "base-uri 'none'", "form-action 'self'", "frame-ancestors 'none'"));
		// the landing page replaces it
		response.setHeader("X-Robots-Tag", "noindex, nofollow");
		chain.doFilter(request, response);
	}
}
