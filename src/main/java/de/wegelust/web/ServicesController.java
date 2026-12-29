package de.wegelust.web;

import de.wegelust.garmin.GarminException;
import de.wegelust.garmin.GarminService;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;

/** Other services from which users get their rides. */
@Controller
@RequestMapping("/einstellungen/dienste")
class ServicesController {

	private final GarminService garmin;
	private final MapPage page;

	ServicesController(GarminService garmin, MapPage page) {
		this.garmin = garmin;
		this.page = page;
	}

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping
	String services(@AuthenticationPrincipal SignedInUser user, Model model) {
		model.addAttribute("garmin", garmin.account(user.id()).orElse(null));
		return page.show("services", user, model);
	}

	@PostMapping("/garmin")
	String setGarminKey(@AuthenticationPrincipal SignedInUser user, @RequestParam String key,
						@RequestParam(required = false) @Nullable LocalDate expiresOn, RedirectAttributes redirect) {
		try {
			garmin.setKey(user.id(), key, expiresOn);
			redirect.addFlashAttribute("garminSaved", true);
		} catch (GarminException e) {
			redirect.addFlashAttribute("garminError", e.getMessage());
		}
		return "redirect:/einstellungen/dienste";
	}

	@PostMapping("/garmin/entfernen")
	String removeGarminKey(@AuthenticationPrincipal SignedInUser user) {
		garmin.removeKey(user.id());
		return "redirect:/einstellungen/dienste";
	}
}
