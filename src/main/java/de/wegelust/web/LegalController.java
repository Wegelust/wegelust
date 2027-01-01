package de.wegelust.web;

import de.wegelust.map.SatelliteImages;
import de.wegelust.user.DemoAccount;
import de.wegelust.WegelustProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Has to be readable without an account. */
@Controller
class LegalController {

	private final WegelustProperties properties;
	private final SatelliteImages satellite;
	private final DemoAccount demo;

	LegalController(WegelustProperties properties, SatelliteImages satellite, DemoAccount demo) {
		this.properties = properties;
		this.satellite = satellite;
		this.demo = demo;
	}

	@GetMapping("/impressum")
	String notice() {
		return "legal-notice";
	}

	/** Only tells about what is available here. */
	@GetMapping("/datenschutz")
	String privacy(Model model) {
		model.addAttribute("cycleRoutes", properties.map().cycleRoutesEnabled());
		model.addAttribute("satellite", satellite.url().isPresent());
		model.addAttribute("demo", demo.isAvailable());
		return "privacy";
	}
}
