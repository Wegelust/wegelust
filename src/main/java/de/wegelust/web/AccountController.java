package de.wegelust.web;

import de.wegelust.gpx.Gpx;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.user.AccountException;
import de.wegelust.user.AccountService;
import de.wegelust.user.Passkeys;
import de.wegelust.user.PasswordCheck;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** What users can do with their own account. */
@Controller
class AccountController {

	private final AccountService accounts;
	private final PasswordCheck passwordCheck;
	private final Passkeys passkeys;
	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final SettingsRepository settings;
	private final JsonMapper mapper;
	private final ImportMap importMap;

	AccountController(AccountService accounts, PasswordCheck passwordCheck, Passkeys passkeys, TourRepository tours,
					  RecordingRepository recordings, SettingsRepository settings, JsonMapper mapper, ImportMap importMap) {
		this.accounts = accounts;
		this.passwordCheck = passwordCheck;
		this.passkeys = passkeys;
		this.tours = tours;
		this.recordings = recordings;
		this.settings = settings;
		this.mapper = mapper;
		this.importMap = importMap;
	}

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/konto")
	String account(@AuthenticationPrincipal SignedInUser user, Model model) {
		model.addAttribute("user", user);
		model.addAttribute("passkeys", passkeys.find(user.getUsername()));
		model.addAttribute("importMap", importMap.imports());
		return "account";
	}

	@PostMapping("/konto/passwort")
	String changePassword(@AuthenticationPrincipal SignedInUser user, @RequestParam String current, @RequestParam String password,
						  @RequestParam String repeated, HttpServletRequest request, Model model) {
		try {
			passwordCheck.check(user, current, request);
			accounts.changePassword(user, password, repeated, request.getSession().getId());
			return "redirect:/konto?passwort";
		} catch (AccountException e) {
			model.addAttribute("passwordError", e.getMessage());
			return account(user, model);
		}
	}

	@PostMapping("/konto/passkeys/entfernen")
	String removePasskey(@AuthenticationPrincipal SignedInUser user, @RequestParam String passkey, @RequestParam String password,
						 HttpServletRequest request, Model model) {
		try {
			passwordCheck.check(user, password, request);
			passkeys.remove(user.getUsername(), passkey, user.isAdmin());
			return "redirect:/konto?passkey";
		} catch (AccountException e) {
			model.addAttribute("passkeyError", e.getMessage());
			return account(user, model);
		}
	}

	@PostMapping("/konto/loeschen")
	String delete(@AuthenticationPrincipal SignedInUser user, @RequestParam String password, HttpServletRequest request, Model model) {
		try {
			passwordCheck.check(user, password, request);
			accounts.delete(user.id());
		} catch (AccountException e) {
			model.addAttribute("deleteError", e.getMessage());
			return account(user, model);
		}
		SecurityContextHolder.clearContext();
		request.getSession().invalidate();
		return "redirect:/anmelden?geloescht";
	}

	/** Everything the user has stored. It can be large, so it is written one by one. */
	@GetMapping("/konto/export")
	void export(@AuthenticationPrincipal SignedInUser user, HttpServletResponse response) throws IOException {
		response.setContentType("application/zip");
		response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"wegelust.zip\"");
		try (ZipOutputStream zip = new ZipOutputStream(response.getOutputStream())) {
			write(zip, "einstellungen.json", mapper.writeValueAsBytes(settings.get(user.id())));
			for (TourSummary summary : tours.findAll(user.id())) {
				Tour tour = tours.findById(user.id(), summary.id()).orElse(null);
				if (tour == null) {
					// deleted in the meantime
					continue;
				}
				String name = "touren/" + fileName(tour.id(), tour.name());
				write(zip, name + ".gpx", Gpx.write(tour.name(), tour.coordinates(), PageController.places(tour)));
				// GPX does not contain what is needed to go on planning
				write(zip, name + ".json", mapper.writeValueAsBytes(tour));
			}
			for (RecordingSummary summary : recordings.findAll(user.id())) {
				Recording recording = recordings.findById(user.id(), summary.id()).orElse(null);
				if (recording != null) {
					write(zip, "aufzeichnungen/" + fileName(recording.id(), recording.name()) + ".gpx",
						recordings.findGpx(user.id(), recording.id()).orElseGet(() ->
							Gpx.write(recording.name(), recording.coordinates(), recording.times(), List.of())));
				}
			}
		}
	}

	/** Names are not unique, so the id is a part of it. */
	private static String fileName(long id, String name) {
		return id + " " + name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").substring(0, Math.min(name.length(), 80));
	}

	private static void write(ZipOutputStream zip, String name, byte[] content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content);
		zip.closeEntry();
	}
}
