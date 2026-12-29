package de.wegelust.web;

import de.wegelust.WegelustProperties;
import de.wegelust.map.SatelliteImages;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Has to be readable without an account. */
@Controller
class LegalController {

	private final WegelustProperties properties;
	private final SatelliteImages satellite;

	LegalController(WegelustProperties properties, SatelliteImages satellite) {
		this.properties = properties;
		this.satellite = satellite;
	}

	@ModelAttribute
	void configuration(Model model) {
		model.addAttribute("legal", properties.legal());
	}

	@GetMapping("/impressum")
	String notice() {
		return "legal-notice";
	}

	/** Only mentions the services that are switched on. */
	@GetMapping("/datenschutz")
	String privacy(Model model) {
		model.addAttribute("satellite", satellite.url().isPresent());
		model.addAttribute("cycleRoutes", properties.map().cycleRoutesEnabled());
		model.addAttribute("demo", !properties.demo().password().isBlank());
		return "privacy";
	}
}
