package de.wegelust.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * What the proxy shows while Wegelust is not running, for example during a deployment. deploy/save-offline-pages.sh saves these
 * pages after each start.
 */
@Controller
class OfflineController {

	private final LandingPage landing;

	OfflineController(LandingPage landing) {
		this.landing = landing;
	}

	/** Instead of the landing page. */
	@GetMapping("/offline/startseite")
	String landing(Model model) {
		return landing.showOffline(model);
	}

	/** Instead of every other page. */
	@GetMapping("/offline/hinweis")
	String notice() {
		return "offline";
	}
}
