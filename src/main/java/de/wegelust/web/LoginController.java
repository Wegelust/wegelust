package de.wegelust.web;

import de.wegelust.user.AccountException;
import de.wegelust.user.AccountService;
import de.wegelust.user.DevAccounts;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.SignIn;
import de.wegelust.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/** Everything on the way to being signed in. */
@Controller
class LoginController {

	private final AccountService accounts;
	private final ImportMap importMap;
	private final List<DevAccounts.Account> devAccounts;
	private final SignIn signIn;

	LoginController(AccountService accounts, ImportMap importMap, ObjectProvider<DevAccounts> devAccounts, SignIn signIn) {
		this.accounts = accounts;
		this.importMap = importMap;
		this.devAccounts = devAccounts.stream().flatMap(dev -> dev.all().stream()).toList();
		this.signIn = signIn;
	}

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/anmelden")
	String login(Model model) {
		model.addAttribute("devAccounts", devAccounts);
		return "login";
	}

	/** Somebody who already is signed in stays that, the button may be in another tab. */
	@PostMapping("/demo")
	String demo(@AuthenticationPrincipal @Nullable SignedInUser user, Authentication authentication,
				HttpServletRequest request, HttpServletResponse response) {
		boolean signedIn = user != null && authentication.getAuthorities().containsAll(user.getAuthorities());
		return signedIn || signIn.toDemo(request, response) ? "redirect:/" : "redirect:/anmelden?demo";
	}

	/** Opened by a page whose session has ended. The route that is planned there must not get lost. */
	@GetMapping("/angemeldet")
	String signedIn() {
		return "signed-in";
	}

	/** The second factor, after the password. */
	@GetMapping("/anmelden/passkey")
	String passkey(Model model) {
		model.addAttribute("importMap", importMap.imports());
		return "passkey";
	}

	/** An admin without a passkey needs one first. */
	@GetMapping("/anmelden/einrichten")
	String setUpPasskey(Model model) {
		model.addAttribute("importMap", importMap.imports());
		return "passkey-setup";
	}

	@GetMapping("/einladung/{token}")
	String invitation(@PathVariable String token, Model model, HttpServletResponse response) {
		keepSecret(response);
		model.addAttribute("valid", accounts.isInvitation(token));
		return "invitation";
	}

	@PostMapping("/einladung/{token}")
	String acceptInvitation(@PathVariable String token, @RequestParam String username, @RequestParam String password,
							@RequestParam String repeated, Model model, HttpServletResponse response) {
		try {
			accounts.acceptInvitation(token, username, password, repeated);
			return "redirect:/anmelden?willkommen";
		} catch (AccountException e) {
			model.addAttribute("error", e.getMessage());
			model.addAttribute("username", username);
			return invitation(token, model, response);
		}
	}

	@GetMapping("/passwort/{token}")
	String newPassword(@PathVariable String token, Model model, HttpServletResponse response) {
		keepSecret(response);
		model.addAttribute("username", accounts.findPasswordLink(token).map(User::username).orElse(null));
		return "new-password";
	}

	@PostMapping("/passwort/{token}")
	String setPassword(@PathVariable String token, @RequestParam String password, @RequestParam String repeated, Model model,
					   HttpServletResponse response) {
		try {
			accounts.resetPassword(token, password, repeated);
			return "redirect:/anmelden?geaendert";
		} catch (AccountException e) {
			model.addAttribute("error", e.getMessage());
			return newPassword(token, model, response);
		}
	}

	/** The address of the page is the secret, no other server may get to know it. */
	private static void keepSecret(HttpServletResponse response) {
		response.setHeader("Referrer-Policy", "no-referrer");
	}
}
