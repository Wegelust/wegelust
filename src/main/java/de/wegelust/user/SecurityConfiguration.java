package de.wegelust.user;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.DelegatingAuthenticationEntryPoint;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.savedrequest.CookieRequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcherEntry;

/** Everything needs a login, unless it is listed here. */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

	/** The scripts can not show the login page, they ask for a login in their own way. */
	private static final RequestMatcher FROM_SCRIPT = request ->
		request.getRequestURI().startsWith("/api/") || request.getHeader("X-Requested-With") != null;

	@Bean
	SecurityFilterChain security(HttpSecurity http, UserRepository users) {
		// In a cookie, because every visitor who is not signed in would otherwise get a session in the database.
		CookieRequestCache requested = new CookieRequestCache();
		requested.setRequestMatcher(SecurityConfiguration::isPage);
		SavedRequestAwareAuthenticationSuccessHandler toRequested = new SavedRequestAwareAuthenticationSuccessHandler();
		toRequested.setRequestCache(requested);

		return http
			.authorizeHttpRequests(requests -> requests
				.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
				.requestMatchers("/css/**", "/js/**", "/vendor/**", "/webjars/**", "/favicon.svg", "/robots.txt").permitAll()
				.requestMatchers("/anmelden", "/error", "/actuator/health").permitAll()
				.requestMatchers("/actuator/**").denyAll()
				.anyRequest().authenticated())
			.addFilterBefore(new UploadFilter(), CsrfFilter.class)
			.addFilterAfter(new OtherUserFilter(), AuthorizationFilter.class)
			// The scripts read the token from a cookie, so a page that is still open can go on after another login.
			.csrf(CsrfConfigurer::spa)
			.requestCache(cache -> cache.requestCache(requested))
			.formLogin(login -> login
				.loginPage("/anmelden")
				.usernameParameter("username")
				.passwordParameter("password")
				.successHandler((request, response, authentication) -> {
					users.loggedIn(((SignedInUser) authentication.getPrincipal()).id());
					toRequested.onAuthenticationSuccess(request, response, authentication);
				})
				.failureHandler((request, response, e) -> response.sendRedirect(request.getContextPath() + "/anmelden?"
					+ (e instanceof LoginProvider.TooManyAttemptsException ? "gebremst" : "fehler"))))
			.logout(logout -> logout.logoutUrl("/abmelden").logoutSuccessUrl("/anmelden?abgemeldet"))
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint(new DelegatingAuthenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/anmelden"),
					new RequestMatcherEntry<>(FROM_SCRIPT, new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))))
			.headers(headers -> headers
				.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
			.build();
	}

	private static boolean isPage(HttpServletRequest request) {
		String accept = request.getHeader("Accept");
		return HttpMethod.GET.matches(request.getMethod()) && !FROM_SCRIPT.matches(request)
			&& accept != null && accept.contains("text/html");
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder(12);
	}
}
