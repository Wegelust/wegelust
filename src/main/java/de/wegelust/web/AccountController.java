package de.wegelust.web;

import de.wegelust.geo.Coordinate;
import de.wegelust.gpx.Gpx;
import de.wegelust.gpx.PoiPlaces;
import de.wegelust.highlight.HighlightRepository;
import de.wegelust.highlight.OwnHighlight;
import de.wegelust.picture.Picture;
import de.wegelust.picture.PictureOwner;
import de.wegelust.picture.PictureService;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.settings.RememberedRepository;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.user.AccountException;
import de.wegelust.user.AccountService;
import de.wegelust.user.Passkeys;
import de.wegelust.user.PasswordCheck;
import de.wegelust.user.SignedInUser;
import de.wegelust.user.SignIn;
import de.wegelust.user.User;
import de.wegelust.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Instant;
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
	private final MapPage page;
	private final UserRepository users;
	private final RememberedRepository remembered;
	private final SignIn signIn;
	private final HighlightRepository highlights;
	private final PictureService pictures;

	AccountController(AccountService accounts, PasswordCheck passwordCheck, Passkeys passkeys, TourRepository tours,
					  RecordingRepository recordings, SettingsRepository settings, JsonMapper mapper, MapPage page,
					  UserRepository users, RememberedRepository remembered, SignIn signIn,
					  HighlightRepository highlights, PictureService pictures) {
		this.accounts = accounts;
		this.passwordCheck = passwordCheck;
		this.passkeys = passkeys;
		this.tours = tours;
		this.recordings = recordings;
		this.settings = settings;
		this.mapper = mapper;
		this.page = page;
		this.users = users;
		this.remembered = remembered;
		this.signIn = signIn;
		this.highlights = highlights;
		this.pictures = pictures;
	}

	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/konto")
	String account(@AuthenticationPrincipal SignedInUser user, Model model) {
		model.addAttribute("passkeys", passkeys.find(user.getUsername()));
		return page.show("account", user, model);
	}

	@PostMapping("/konto/passwort")
	String changePassword(@AuthenticationPrincipal SignedInUser user, Authentication authentication, HttpServletResponse response,
						  @RequestParam String current, @RequestParam String password,
						  @RequestParam String repeated, HttpServletRequest request, Model model) {
		try {
			passwordCheck.check(user, current, request);
			accounts.changePassword(user, password, repeated, request.getSession().getId());
			signIn.passwordChanged(request, response, authentication);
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
		// Not closed after an exception: that would complete the file, and nobody would notice that something is missing.
		ZipOutputStream zip = new ZipOutputStream(response.getOutputStream());
		User account = users.findById(user.id()).orElseThrow();
		write(zip, "konto.json", mapper.writeValueAsBytes(new Account(account.username(), account.createdAt(), account.lastLoginAt(),
			passkeys.find(account.username()))));
		// the last choices for the map, the start of round trips and the form for trips
		write(zip, "gemerkt.json", mapper.writeValueAsBytes(remembered.get(user.id())));
		write(zip, "einstellungen.json", mapper.writeValueAsBytes(settings.get(user.id())));
		write(zip, "einstellungen-karte.json", mapper.writeValueAsBytes(settings.getMap(user.id())));
		List<OwnHighlight> own = highlights.findAll(user.id());
		write(zip, "highlights.json", mapper.writeValueAsBytes(own));
		for (OwnHighlight highlight : own) {
			writePictures(zip, user, "highlights/" + fileName(highlight.id(), highlight.name()), PictureOwner.highlight(highlight.id()), List.of());
		}
		for (TourSummary summary : tours.findAll(user.id())) {
			Tour tour = tours.findById(user.id(), summary.id()).orElse(null);
			if (tour == null) {
				// deleted in the meantime
				continue;
			}
			String name = "touren/" + fileName(tour.id(), tour.name());
			write(zip, name + ".gpx", Gpx.write(tour.name(), tour.coordinates(), PageController.places(tour, highlights.findByTour(user.id(), tour.id()))));
			// GPX does not contain what is needed to go on planning
			write(zip, name + ".json", mapper.writeValueAsBytes(tour));
			writePictures(zip, user, name, PictureOwner.tour(tour.id()), tour.coordinates());
		}
		List<RecordingSummary> rides = recordings.findAll(user.id());
		// a GPX file does not tell which bike it was
		write(zip, "aufzeichnungen.json", mapper.writeValueAsBytes(rides));
		for (RecordingSummary summary : rides) {
			Recording recording = recordings.findById(user.id(), summary.id()).orElse(null);
			if (recording != null) {
				write(zip, "aufzeichnungen/" + fileName(recording.id(), recording.name()) + ".gpx",
					recordings.findGpx(user.id(), recording.id()).orElseGet(() ->
						Gpx.write(recording.name(), recording.coordinates(), recording.times(),
							highlights.findByRecording(user.id(), recording.id()).stream().map(PoiPlaces::toPlace).toList())));
				byte[] fit = recordings.findFit(user.id(), recording.id()).orElse(null);
				if (fit != null) {
					write(zip, "aufzeichnungen/" + fileName(recording.id(), recording.name()) + ".fit", fit);
				}
				writePictures(zip, user, "aufzeichnungen/" + fileName(recording.id(), recording.name()),
					PictureOwner.recording(recording.id()), recording.coordinates());
			}
		}
		zip.finish();
	}

	/** With a file that contains what the pictures themselves no longer tell, such as their position. */
	private void writePictures(ZipOutputStream zip, SignedInUser user, String name, PictureOwner owner, List<Coordinate> line)
		throws IOException {
		List<Picture> found = pictures.find(user.id(), owner, line);
		if (!found.isEmpty()) {
			write(zip, name + " Bilder/bilder.json", mapper.writeValueAsBytes(found));
		}
		for (Picture picture : found) {
			byte[] content = pictures.findContent(user.id(), picture.id(), false).orElse(null);
			if (content != null) {
				write(zip, name + " Bilder/" + picture.id() + ".jpg", content);
			}
		}
	}

	/** Names are not unique, so the id is a part of it. */
	private static String fileName(long id, String name) {
		String safe = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
		// never a half of a character that takes two, such as an emoji
		int length = Math.min(safe.codePointCount(0, safe.length()), 80);
		return id + " " + safe.substring(0, safe.offsetByCodePoints(0, length));
	}

	private static void write(ZipOutputStream zip, String name, byte[] content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content);
		zip.closeEntry();
	}

	private record Account(String username, Instant createdAt, @Nullable Instant lastLoginAt, List<Passkeys.Passkey> passkeys) {
	}
}
