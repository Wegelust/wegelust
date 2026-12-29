package de.wegelust.user;

import java.time.Duration;
import com.webauthn4j.util.exception.WebAuthnException;
import com.webauthn4j.verifier.exception.VerificationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;

import java.util.Map;

/** What the script passkeys.js needs to create and to use passkeys. */
@RestController
class PasskeyController {

	private static final Logger LOG = LoggerFactory.getLogger(PasskeyController.class);

	private static final String OPTIONS = PasskeyController.class.getName() + ".options";
	private static final String OPTIONS_CREATED = OPTIONS + ".created";
	/** The browser waits for five minutes. */
	private static final Duration OPTIONS_VALIDITY = Duration.ofMinutes(6);

	private final Passkeys passkeys;
	private final SignIn signIn;
	private final PasswordCheck passwordCheck;
	private final UserSessions sessions;

	PasskeyController(Passkeys passkeys, SignIn signIn, PasswordCheck passwordCheck, UserSessions sessions) {
		this.passkeys = passkeys;
		this.signIn = signIn;
		this.passwordCheck = passwordCheck;
		this.sessions = sessions;
	}

	@PostMapping(path = "/passkeys/optionen", produces = MediaType.APPLICATION_JSON_VALUE)
	String creationOptions(Authentication user, HttpServletRequest request, HttpSession session,
						   @RequestParam(defaultValue = "") String password) {
		// at the first one the password has just been entered
		if (!SignInStep.PASSKEY_SETUP.isNextFor(user)) {
			passwordCheck.check((SignedInUser) user.getPrincipal(), password, request);
		} else {
			checkIsFirst(user);
		}
		PublicKeyCredentialCreationOptions options = passkeys.creationOptions(user);
		keep(session, options);
		return passkeys.toJson(options);
	}

	/** The first passkey of an admin completes signing in. */
	@PostMapping("/passkeys")
	Map<String, String> register(Authentication user, HttpServletRequest request, HttpServletResponse response, @RequestBody String answer) {
		if (SignInStep.PASSKEY_SETUP.isNextFor(user)) {
			checkIsFirst(user);
		}
		PublicKeyCredentialCreationOptions options = options(request.getSession(), PublicKeyCredentialCreationOptions.class);
		// somebody else may have signed in since then, in the same session
		if (!options.getUser().getName().equals(user.getName())) {
			LOG.warn("The options belong to somebody else, not to {}", user.getPrincipal());
			throw new IllegalArgumentException("Options of somebody else");
		}
		passkeys.register(options, answer);
		// whoever got in with nothing but the password must not stay, and could even remove the passkey
		sessions.end(user.getName(), request.getSession().getId());
		if (SignInStep.PASSKEY_SETUP.isNextFor(user)) {
			signIn.complete(request, response, user);
		}
		return Map.of("location", request.getContextPath() + "/konto");
	}

	/** Somebody who only knows the password must not go on with an old session after the admin has set up a passkey. */
	private void checkIsFirst(Authentication user) {
		if (passkeys.exist(user.getName())) {
			throw new AccountException("Dein Konto hat inzwischen einen Passkey. Melde dich noch einmal an.");
		}
	}

	@PostMapping(path = "/anmelden/passkey/optionen", produces = MediaType.APPLICATION_JSON_VALUE)
	String requestOptions(Authentication user, HttpSession session) {
		PublicKeyCredentialRequestOptions options = passkeys.requestOptions(user);
		keep(session, options);
		return passkeys.toJson(options);
	}

	@PostMapping("/anmelden/passkey")
	Map<String, String> signIn(Authentication user, HttpServletRequest request, HttpServletResponse response, @RequestBody String answer) {
		passkeys.verify(options(request.getSession(), PublicKeyCredentialRequestOptions.class), answer, user.getName());
		signIn.complete(request, response, user);
		return Map.of("location", signIn.destination(request, response));
	}

	private static void keep(HttpSession session, Object options) {
		session.setAttribute(OPTIONS, options);
		session.setAttribute(OPTIONS_CREATED, System.currentTimeMillis());
	}

	/** Each can only be answered once, and not much later. */
	private static <T> T options(HttpSession session, Class<T> type) {
		Object options = session.getAttribute(OPTIONS);
		session.removeAttribute(OPTIONS);
		if (!type.isInstance(options) || !(session.getAttribute(OPTIONS_CREATED) instanceof Long created)
			|| System.currentTimeMillis() - created > OPTIONS_VALIDITY.toMillis()) {
			throw new IllegalArgumentException("There are no options to answer");
		}
		return type.cast(options);
	}

	@ExceptionHandler
	ProblemDetail rejected(AccountException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
	}

	@ExceptionHandler({VerificationException.class, WebAuthnException.class, JacksonException.class, IllegalArgumentException.class})
	ProblemDetail rejected(RuntimeException e) {
		LOG.info("Rejected a passkey: {}", e.getClass().getSimpleName());
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
			"Der Passkey wurde nicht angenommen. Versuche es noch einmal.");
	}
}
