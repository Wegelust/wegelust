package de.wegelust.web;

import de.wegelust.map.MapKeyException;
import de.wegelust.map.SatelliteImages;
import de.wegelust.region.RegionException;
import de.wegelust.region.RegionService;
import de.wegelust.user.AccountException;
import de.wegelust.user.AccountService;
import de.wegelust.user.OneTimeLink;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpServletResponse;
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
import java.util.List;

import static java.util.stream.Collectors.toMap;

/** Users and map data, only for admins. */
@Controller
@RequestMapping("/verwaltung")
class AdministrationController {

	private final AccountService accounts;
	private final RegionService regions;
	private final SatelliteImages satellite;
	private final MapPage page;

	AdministrationController(AccountService accounts, RegionService regions, SatelliteImages satellite,
							 MapPage page) {
		this.accounts = accounts;
		this.regions = regions;
		this.satellite = satellite;
		this.page = page;
	}

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping
	String overview() {
		return "redirect:/verwaltung/nutzer";
	}

	@GetMapping("/nutzer")
	String users(@AuthenticationPrincipal SignedInUser admin, Model model) {
		model.addAttribute("users", accounts.users());
		model.addAttribute("invitations", accounts.openInvitations());
		model.addAttribute("notes", accounts.usedInvitations().stream()
			.collect(toMap(OneTimeLink::userId, OneTimeLink::note, (first, _) -> first)));
		return show("users", admin, model);
	}

	/** The link is part of this answer instead of a redirect, so it is not stored anywhere. */
	@PostMapping("/nutzer/einladen")
	String invite(@AuthenticationPrincipal SignedInUser admin, @RequestParam String note,
				  @RequestParam(name = "admin", defaultValue = "false") boolean asAdmin, Model model) {
		if (note.isBlank() || note.length() > 100) {
			model.addAttribute("error", "Schreibe dazu, für wen die Einladung ist.");
			return users(admin, model);
		}
		model.addAttribute("link", accounts.invite(note, asAdmin));
		model.addAttribute("linkTitle", "Einladung für " + note.strip());
		model.addAttribute("linkHint", "Gilt 7 Tage und nur einmal.");
		return users(admin, model);
	}

	@PostMapping("/nutzer/einladung-zurueckziehen")
	String revoke(@RequestParam long invitation) {
		accounts.revokeInvitation(invitation);
		return "redirect:/verwaltung/nutzer";
	}

	@PostMapping("/nutzer/passwort-link")
	String passwordLink(@AuthenticationPrincipal SignedInUser admin, @RequestParam("user") long userId,
						@RequestParam String username, Model model) {
		try {
			model.addAttribute("link", accounts.createPasswordLink(userId));
			model.addAttribute("linkTitle", "Neues Passwort für " + username);
			model.addAttribute("linkHint", "Gilt 24 Stunden und nur einmal. Das alte Passwort gilt, bis ein neues gewählt ist.");
		} catch (AccountException e) {
			model.addAttribute("error", e.getMessage());
		}
		return users(admin, model);
	}

	@PostMapping("/nutzer/sperren")
	String lock(@AuthenticationPrincipal SignedInUser admin, @RequestParam("user") long userId, @RequestParam boolean locked,
				RedirectAttributes redirect) {
		return change(admin, userId, redirect, () -> accounts.setLocked(userId, locked));
	}

	@PostMapping("/nutzer/loeschen")
	String delete(@AuthenticationPrincipal SignedInUser admin, @RequestParam("user") long userId, RedirectAttributes redirect) {
		return change(admin, userId, redirect, () -> accounts.delete(userId));
	}

	private static String change(SignedInUser admin, long userId, RedirectAttributes redirect, Runnable change) {
		try {
			if (admin.id() == userId) {
				redirect.addFlashAttribute("error", "Dein eigenes Konto änderst du unter „Konto“.");
			} else {
				change.run();
			}
		} catch (AccountException e) {
			redirect.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/verwaltung/nutzer";
	}

	@GetMapping("/regionen")
	String regions(@AuthenticationPrincipal SignedInUser admin, Model model) {
		model.addAttribute("regions", regions.findAll());
		model.addAttribute("progress", regions.progress().orElse(null));
		try {
			model.addAttribute("available", regions.available());
		} catch (RegionException e) {
			model.addAttribute("available", List.of());
			model.addAttribute("directoryError", e.getMessage());
		}
		return show("regions", admin, model);
	}

	/** Imports a region for the first time, or again. */
	@PostMapping("/regionen/importieren")
	String importRegion(@RequestParam String region, RedirectAttributes redirect) {
		try {
			regions.request(region);
		} catch (RegionException e) {
			redirect.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/verwaltung/regionen";
	}

	@GetMapping("/karten")
	String maps(@AuthenticationPrincipal SignedInUser admin, Model model) {
		model.addAttribute("key", satellite.key().orElse(null));
		return show("maps", admin, model);
	}

	@PostMapping("/karten")
	String setMapKey(@RequestParam String key, @RequestParam LocalDate expiresOn, RedirectAttributes redirect) {
		try {
			satellite.setKey(key, expiresOn);
		} catch (MapKeyException e) {
			redirect.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/verwaltung/karten";
	}

	@PostMapping("/karten/entfernen")
	String removeMapKey() {
		satellite.removeKey();
		return "redirect:/verwaltung/karten";
	}

	@PostMapping("/regionen/entfernen")
	String removeRegion(@RequestParam String region) {
		regions.remove(region);
		return "redirect:/verwaltung/regionen";
	}

	/** @param tab name of the fragment in administration.html */
	private String show(String tab, SignedInUser admin, Model model) {
		model.addAttribute("tab", tab);
		return page.show("administration", admin, model);
	}
}
