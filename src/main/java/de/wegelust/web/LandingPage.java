package de.wegelust.web;

import de.wegelust.WegelustProperties;
import de.wegelust.usage.Usage;
import de.wegelust.user.DemoAccount;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

import java.util.List;

/** What everybody sees who is not signed in: what Wegelust is, and the ways into it. */
@Component
class LandingPage {

	/** All that landing.js imports. With the other scripts in the map, the page would be twice as large. */
	private static final List<String> SCRIPTS = List.of("/js/cloud.js", "/js/crown.js", "/js/rider.js");

	private final DemoAccount demo;
	private final Usage usage;
	private final ImportMap importMap;
	private final boolean weather;
	private final WegelustProperties.Support support;

	LandingPage(DemoAccount demo, Usage usage, ImportMap importMap, WegelustProperties properties) {
		this.demo = demo;
		this.usage = usage;
		this.importMap = importMap;
		this.weather = properties.weather().enabled();
		this.support = properties.support();
	}

	/** Returns the name of the template. */
	String show(Model model, HttpServletResponse response) {
		usage.visited();
		// the only page that search engines may list, see ContentSecurityPolicy
		response.setHeader("X-Robots-Tag", "all");
		model.addAttribute("weather", weather);
		model.addAttribute("support", support);
		model.addAttribute("offline", false);
		model.addAttribute("importMap", importMap.imports(SCRIPTS));
		model.addAttribute("demoAvailable", demo.isAvailable());
		return "landing";
	}

	/** For the time when Wegelust is not running: without the demo, and nobody is counted. */
	String showOffline(Model model) {
		model.addAttribute("weather", weather);
		model.addAttribute("support", support);
		model.addAttribute("offline", true);
		return "landing";
	}
}
