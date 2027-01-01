package de.wegelust.web;

import de.wegelust.usage.Usage;
import de.wegelust.user.DemoAccount;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

/** What everybody sees who is not signed in: what Wegelust is, and the ways into it. */
@Component
class LandingPage {

	private final DemoAccount demo;
	private final Usage usage;

	LandingPage(DemoAccount demo, Usage usage) {
		this.demo = demo;
		this.usage = usage;
	}

	/** Returns the name of the template. */
	String show(Model model) {
		usage.visited();
		model.addAttribute("demoAvailable", demo.isAvailable());
		return "landing";
	}

	/** For the time when Wegelust is not running: without the demo, and nobody is counted. */
	String showOffline(Model model) {
		model.addAttribute("offline", true);
		return "landing";
	}
}
