package de.wegelust.user;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import de.wegelust.WegelustProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.ServletException;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/** Keeps a single address from occupying the server. Comes before everything that needs the database. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestLimit extends OncePerRequestFilter {

	/** So much more is allowed for a large network of IPv6 addresses, see {@link LoginAttempts#largeNetwork}. */
	static final int LARGE_NETWORK = 5;
	private static final Duration WINDOW = Duration.ofMinutes(1);
	/** Cheap, and a single page needs many of them. */
	static final Pattern STATIC = Pattern.compile("/(css|js|vendor|webjars|images)/.*");
	private static final Pattern SIGN_IN = Pattern.compile("/(anmelden|einladung|passwort|demo)(/.*)?");

	private final Cache<String, AtomicInteger> requests = Caffeine.newBuilder().expireAfterWrite(WINDOW)
		.scheduler(Scheduler.systemScheduler()).maximumSize(100_000).build();
	private final Cache<String, AtomicInteger> signIns = Caffeine.newBuilder().expireAfterWrite(WINDOW)
		.scheduler(Scheduler.systemScheduler()).maximumSize(100_000).build();
	private final WegelustProperties.Users limits;

	RequestLimit(WegelustProperties properties) {
		this.limits = properties.users();
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {

		// decoded, otherwise /%61nmelden would not be recognized
		String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
		if (!STATIC.matcher(path).matches()) {
			boolean allowed = count(requests, request, limits.requestsPerMinute())
				&& (!SIGN_IN.matcher(path).matches() || count(signIns, request, limits.signInRequestsPerMinute()));
			if (!allowed) {
				response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
				response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(WINDOW.toSeconds()));
				response.setContentType("text/plain;charset=UTF-8");
				response.getWriter().write("Zu viele Anfragen. Versuche es in einer Minute noch einmal.");
				return;
			}
		}
		chain.doFilter(request, response);
	}

	private static boolean count(Cache<String, AtomicInteger> counters, HttpServletRequest request, int max) {
		String address = request.getRemoteAddr();
		return count(counters, LoginAttempts.network(address), max)
			&& count(counters, "large " + LoginAttempts.largeNetwork(address), LARGE_NETWORK * max);
	}

	private static boolean count(Cache<String, AtomicInteger> counters, String network, int max) {
		return counters.get(network, _ -> new AtomicInteger()).incrementAndGet() <= max;
	}
}
