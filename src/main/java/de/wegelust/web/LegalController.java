package de.wegelust.web;

import de.wegelust.garmin.GarminService;
import de.wegelust.map.SatelliteImages;
import de.wegelust.user.DemoAccount;
import de.wegelust.WegelustProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Has to be readable without an account. */
@Controller
class LegalController {

	private final WegelustProperties properties;
	private final SatelliteImages satellite;
	private final DemoAccount demo;
	private final GarminService garmin;

	LegalController(WegelustProperties properties, SatelliteImages satellite, DemoAccount demo, GarminService garmin) {
		this.properties = properties;
		this.satellite = satellite;
		this.demo = demo;
		this.garmin = garmin;
	}

	@ModelAttribute("legal")
	WegelustProperties.Legal legal() {
		return properties.legal();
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
		model.addAttribute("weather", properties.weather().enabled());
		model.addAttribute("demo", demo.isAvailable());
		model.addAttribute("garmin", garmin.isAvailable());
		return "privacy";
	}
}
