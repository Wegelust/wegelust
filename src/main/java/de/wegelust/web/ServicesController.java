package de.wegelust.web;

import de.wegelust.garmin.GarminAccount;
import de.wegelust.garmin.GarminException;
import de.wegelust.garmin.GarminService;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.UploadTokens;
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
	private final UploadTokens uploadTokens;
	private final Site site;
	private final MapPage page;

	ServicesController(GarminService garmin, UploadTokens uploadTokens, Site site, MapPage page) {
		this.garmin = garmin;
		this.uploadTokens = uploadTokens;
		this.site = site;
		this.page = page;
	}

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping
	String services(@AuthenticationPrincipal SignedInUser user, Model model) {
		GarminAccount account = garmin.account(user.id()).orElse(null);
		model.addAttribute("garmin", account);
		model.addAttribute("garminExpired", account != null && garmin.isExpired(account));
		model.addAttribute("garminExpiresInDays", account == null ? null : garmin.expiresSoonInDays(account).orElse(null));
		model.addAttribute("uploadToken", uploadTokens.find(user.id()).orElse(null));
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
	String removeGarminKey(@AuthenticationPrincipal SignedInUser user, RedirectAttributes redirect) {
		garmin.removeKey(user.id());
		redirect.addFlashAttribute("garminRemoved", true);
		return "redirect:/einstellungen/dienste";
	}

	/** The token is part of this answer instead of a redirect, so it is not stored anywhere. */
	@PostMapping("/apple")
	String createUploadToken(@AuthenticationPrincipal SignedInUser user, Model model) {
		model.addAttribute("newUploadToken", uploadTokens.create(user.id()));
		model.addAttribute("uploadAddress", site.address(""));
		return services(user, model);
	}

	@PostMapping("/apple/entfernen")
	String revokeUploadToken(@AuthenticationPrincipal SignedInUser user) {
		uploadTokens.revoke(user.id());
		return "redirect:/einstellungen/dienste";
	}
}
