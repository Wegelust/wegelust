package de.wegelust.user;

import de.wegelust.usage.Usage;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.LogoutConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.DelegatingAuthenticationEntryPoint;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.savedrequest.CookieRequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcherEntry;

import java.io.IOException;

/** Everything needs a login, unless it is listed here. */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

	/** The scripts can not show the login page, they ask for a login in their own way. */
	private static final RequestMatcher FROM_SCRIPT = request ->
		request.getRequestURI().startsWith("/api/") || request.getHeader("X-Requested-With") != null;

	/** Apps send rides with a token. A session does not count here, so other pages can not make use of it. */
	@Bean
	@Order(1)
	SecurityFilterChain ridesOfApps(HttpSecurity http, UploadTokens tokens) {
		return http
			.securityMatcher("/api/rides", "/api/rides/**")
			.authorizeHttpRequests(requests -> requests
				.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
				.anyRequest().hasAuthority(UploadTokenFilter.AUTHORITY))
			.addFilterBefore(new UploadTokenFilter(tokens), AnonymousAuthenticationFilter.class)
			.csrf(CsrfConfigurer::disable)
			.logout(LogoutConfigurer::disable)
			.requestCache(RequestCacheConfigurer::disable)
			.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
				.accessDeniedHandler((_, response, _) -> response.sendError(HttpStatus.UNAUTHORIZED.value())))
			.build();
	}

	/** Metrics are only for the monitoring, which has no login. They have an own port that nobody can reach from outside. */
	@Bean
	@Order(2)
	@ConditionalOnProperty("management.server.port")
	SecurityFilterChain metrics(HttpSecurity http) {
		return http
			.securityMatcher("/actuator/prometheus")
			.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
			.requestCache(RequestCacheConfigurer::disable)
			.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.build();
	}

	/** Whoever knows a link may look at what is shared. A session does not matter here, also its owner sees what others see. */
	@Bean
	@Order(3)
	SecurityFilterChain shared(HttpSecurity http) {
		return http
			.securityMatcher("/geteilt/**")
			.authorizeHttpRequests(requests -> requests
				.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
				.requestMatchers(HttpMethod.GET, "/geteilt/**").permitAll()
				.anyRequest().denyAll())
			.logout(LogoutConfigurer::disable)
			.requestCache(RequestCacheConfigurer::disable)
			.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.FORBIDDEN)))
			// The address is the secret, no other server may get to know it.
			.headers(headers -> headers.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
			.build();
	}

	@Bean
	SecurityFilterChain security(HttpSecurity http, UserRepository users, CookieRequestCache requested, Usage usage) {
		SavedRequestAwareAuthenticationSuccessHandler toRequested = new SavedRequestAwareAuthenticationSuccessHandler();
		toRequested.setRequestCache(requested);
		String[] invited = {Role.ADMIN.name(), Role.USER.name()};

		return http
			.authorizeHttpRequests(requests -> requests
				.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
				.requestMatchers("/css/**", "/js/**", "/vendor/**", "/webjars/**", "/images/**", "/robots.txt").permitAll()
				// The pages link to them with a hash of the content in the name.
				.requestMatchers("/favicon*.svg", "/favicon*.ico", "/apple-touch-icon*.png", "/social-preview*.png").permitAll()
				.requestMatchers("/anmelden", "/einladung/*", "/passwort/*", "/impressum", "/datenschutz", "/demo", "/offline/*", "/error", "/actuator/health").permitAll()
				.requestMatchers(SecurityConfiguration::isLandingPage).permitAll()
				.requestMatchers("/actuator/**").denyAll()
				.requestMatchers("/anmelden/passkey", "/anmelden/passkey/**").hasAuthority(SignInStep.PASSKEY.authority())
				.requestMatchers("/anmelden/einrichten").hasAuthority(SignInStep.PASSKEY_SETUP.authority())
				.requestMatchers("/passkeys", "/passkeys/**")
				.hasAnyAuthority(SignInStep.PASSKEY_SETUP.authority(), "ROLE_ADMIN", "ROLE_USER")
				.requestMatchers("/verwaltung", "/verwaltung/**").hasRole(Role.ADMIN.name())
				// The shared account must not show the homes of others, or belong to one of them.
				.requestMatchers("/touren/import", "/touren/*/bilder", "/aufzeichnungen/*/bilder", "/api/import/**").hasAnyRole(invited)
				// Everybody could make something public there, and nobody would be responsible for it.
				.requestMatchers("/touren/*/teilen/**", "/aufzeichnungen/*/teilen/**").hasAnyRole(invited)
				.requestMatchers(HttpMethod.POST, "/konto/**", "/einstellungen/dienste/**").hasAnyRole(invited)
				.anyRequest().hasAnyRole(Role.ADMIN.name(), Role.USER.name(), Role.DEMO.name()))
			.addFilterBefore(new CurrentUserFilter(users), AnonymousAuthenticationFilter.class)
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
					for (SignInStep step : SignInStep.values()) {
						if (step.isNextFor(authentication)) {
							response.sendRedirect(request.getContextPath() + step.path());
							return;
						}
					}
					SignedInUser user = (SignedInUser) authentication.getPrincipal();
					users.loggedIn(user.id());
					usage.signedIn(user.isDemo());
					toRequested.onAuthenticationSuccess(request, response, authentication);
				})
				.failureHandler((request, response, e) -> response.sendRedirect(request.getContextPath() + "/anmelden?"
					+ (e instanceof LoginProvider.TooManyAttemptsException ? "gebremst" : "fehler"))))
			.logout(logout -> logout.logoutUrl("/abmelden").logoutSuccessUrl("/"))
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint(new DelegatingAuthenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/anmelden"),
					new RequestMatcherEntry<>(FROM_SCRIPT, new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))))
				.accessDeniedHandler(SecurityConfiguration::denied))
			.headers(headers -> headers
				.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
			.build();
	}

	/** Who has not finished signing in continues with that, everybody else may not do this. */
	private static void denied(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e) throws IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		for (SignInStep step : SignInStep.values()) {
			if (step.isNextFor(authentication) && !(e instanceof CsrfException)) {
				if (FROM_SCRIPT.matches(request)) {
					response.sendError(HttpStatus.UNAUTHORIZED.value());
				} else {
					response.sendRedirect(request.getContextPath() + step.path());
				}
				return;
			}
		}
		response.sendError(HttpStatus.FORBIDDEN.value());
	}

	/** In a cookie, because every visitor who is not signed in would otherwise get a session in the database. */
	@Bean
	CookieRequestCache requestedPage() {
		CookieRequestCache requested = new CookieRequestCache();
		requested.setRequestMatcher(SecurityConfiguration::isPage);
		return requested;
	}

	/** The planner has the same address. Only who is not signed in at all gets the landing page instead. */
	private static boolean isLandingPage(HttpServletRequest request) {
		return HttpMethod.GET.matches(request.getMethod()) && request.getRequestURI().equals(request.getContextPath() + "/")
			&& !FROM_SCRIPT.matches(request)
			&& SecurityContextHolder.getContext().getAuthentication() instanceof AnonymousAuthenticationToken;
	}

	private static boolean isPage(HttpServletRequest request) {
		String accept = request.getHeader("Accept");
		// the pages for signing in are not where somebody wants to go
		return HttpMethod.GET.matches(request.getMethod()) && !FROM_SCRIPT.matches(request)
			&& !request.getRequestURI().startsWith(request.getContextPath() + "/anmelden")
			&& accept != null && accept.contains("text/html");
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder(12);
	}
}
