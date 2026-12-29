package de.wegelust.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.CacheControl;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import jakarta.servlet.http.HttpServletResponse;

@Controller
class LoginController {

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/anmelden")
	String login() {
		return "login";
	}

	/** Opened by a page whose session has ended. The route that is planned there must not get lost. */
	@GetMapping("/angemeldet")
	String signedIn() {
		return "signed-in";
	}
}
