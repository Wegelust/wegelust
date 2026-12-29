package de.wegelust.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Has to be readable without an account. */
@Controller
class LegalController {

	@GetMapping("/impressum")
	String notice() {
		return "legal-notice";
	}
}
