package de.wegelust.web;

import de.wegelust.WegelustProperties;
import de.wegelust.achievement.AchievementService;
import de.wegelust.analysis.ElevationProfile;
import de.wegelust.analysis.RideTimes;
import de.wegelust.export.TourExport;
import de.wegelust.geo.Coordinate;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.gpx.Gpx;
import de.wegelust.importing.ImportService;
import de.wegelust.importing.ImportService.ImportResult;
import de.wegelust.importing.ImportService.ImportType;
import de.wegelust.importing.Upload;
import de.wegelust.picture.PictureOwner;
import de.wegelust.picture.PictureService;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.region.RegionService;
import de.wegelust.routing.Bike;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RoutingData;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.share.Share;
import de.wegelust.share.ShareRepository;
import de.wegelust.share.SharedTour;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

@Controller
class PageController {

	private final WegelustProperties properties;
	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final OwnLines own;
	private final TourOverviewService overview;
	private final ImportService importService;
	private final SettingsRepository settings;
	private final RegionService regions;
	private final RoutingData routingData;
	private final Geocoder places;
	private final MapPage page;
	private final LandingPage landing;
	private final PictureService pictures;
	private final AchievementService achievements;
	private final ShareRepository shares;
	private final JsonMapper mapper;

	PageController(WegelustProperties properties, TourRepository tours, RecordingRepository recordings,
				   OwnLines own, TourOverviewService overview, ImportService importService, SettingsRepository settings,
				   RegionService regions, RoutingData routingData, Geocoder places, MapPage page, LandingPage landing,
				   PictureService pictures, AchievementService achievements, ShareRepository shares, JsonMapper mapper) {
		this.properties = properties;
		this.tours = tours;
		this.recordings = recordings;
		this.own = own;
		this.overview = overview;
		this.importService = importService;
		this.settings = settings;
		this.regions = regions;
		this.routingData = routingData;
		this.places = places;
		this.page = page;
		this.landing = landing;
		this.pictures = pictures;
		this.achievements = achievements;
		this.shares = shares;
		this.mapper = mapper;
	}

	/** The page contains what the user has chosen last. The back button must not bring back an older choice. */
	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/")
	String start(@AuthenticationPrincipal @Nullable SignedInUser user, Model model, HttpServletResponse response) {
		return user == null ? landing.show(model, response) : planner(user, model);
	}

	private String planner(SignedInUser user, Model model) {
		return page.show("planner", user, model);
	}

	@GetMapping("/touren/{id}/bearbeiten")
	String planner(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		RouteMode mode = own.tour(user, id).mode();
		// an imported route has no waypoints that could be changed, and the demo can not plan trips
		return mode == RouteMode.IMPORTED || mode == RouteMode.MULTI_DAY && user.isDemo() ? "redirect:/touren/" + id : planner(user, model);
	}

	/** A new route along an imported one. */
	@GetMapping("/touren/{id}/planen")
	String planFromTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		return own.tour(user, id).mode() == RouteMode.IMPORTED ? planner(user, model) : "redirect:/touren/" + id;
	}

	@GetMapping("/aufzeichnungen/{id}/planen")
	String planFromRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		own.recording(user, id);
		return planner(user, model);
	}

	@GetMapping("/touren/{id}/gpx")
	ResponseEntity<byte[]> export(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Tour tour = own.tour(user, id);
		return download(tour.name(), TourExport.toGpx(tour));
	}

	/** A course for Garmin devices. */
	@GetMapping("/touren/{id}/fit")
	ResponseEntity<byte[]> exportCourse(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Tour tour = own.tour(user, id);
		return download(tour.name(), ".fit", "application/vnd.ant.fit",
			TourExport.toFit(tour, speed(user, tour), Instant.now()));
	}

	/** The usual one of the bike, unless the tour has its own. */
	private double speed(SignedInUser user, Tour tour) {
		return tour.speed() == null ? settings.get(user.id()).speed(tour.bike()) : tour.speed();
	}

	/** The uploaded file if there is one, because it contains more than Wegelust reads from it. */
	@GetMapping("/aufzeichnungen/{id}/gpx")
	ResponseEntity<byte[]> exportRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Recording recording = own.recording(user, id);
		return download(recording.name(), recordings.findGpx(user.id(), id)
			.orElseGet(() -> Gpx.write(recording.name(), recording.coordinates(), recording.times(), List.of())));
	}

	static ResponseEntity<byte[]> download(String name, byte[] gpx) {
		return download(name, ".gpx", "application/gpx+xml", gpx);
	}

	private static ResponseEntity<byte[]> download(String name, String extension, String mediaType, byte[] content) {
		String fileName = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_") + extension;
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(mediaType))
			.header(HttpHeaders.CONTENT_DISPOSITION,
				ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString())
			.body(content);
	}

	@GetMapping("/touren")
	String tours(@AuthenticationPrincipal SignedInUser user, Model model) {
		List<TourSummary> planned = tours.findAll(user.id());
		model.addAttribute("tours", planned);
		model.addAttribute("filterBikes", RideMonth.bikes(planned.stream().map(TourSummary::bike).toList()));
		return toursPage("planned", user, model);
	}

	/** Tours and rides with a public link. The list only exists as long as there are any. */
	@GetMapping("/touren/geteilt")
	String shared(@AuthenticationPrincipal SignedInUser user, Model model) {
		List<SharedTour> shared = shares.findAll(user.id());
		if (shared.isEmpty()) {
			return "redirect:/touren";
		}
		model.addAttribute("shared", shared);
		return toursPage("shared", user, model);
	}

	@GetMapping("/aufzeichnungen")
	String recordings(@AuthenticationPrincipal SignedInUser user, Model model) {
		List<RecordingSummary> rides = recordings.findAll(user.id());
		// the list must not wait for new rides being compared
		List<RideMonth> months = RideMonth.group(rides, overview.knownWays(user.id()), properties.timeZone());
		model.addAttribute("months", months);
		model.addAttribute("filterYears", RideMonth.years(months));
		model.addAttribute("filterBikes", RideMonth.bikes(rides.stream().map(RecordingSummary::bike).toList()));
		// part of the page, so that the mountains are visible at once
		achievements.findKnown(user.id()).ifPresent(known -> {
			model.addAttribute("knownAchievements", mapper.writeValueAsString(known.achievements()));
			model.addAttribute("achievementsOutdated", known.outdated());
		});
		return toursPage("ridden", user, model);
	}

	@GetMapping("/touren/{id}")
	String tour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		Tour tour = own.tour(user, id);
		model.addAttribute("tour", tour);
		model.addAttribute("changeable", !tours.isPrepared(user.id(), id));
		ShareController.addShare(shares, user, Share.Target.tour(id), tour.coordinates(), model);
		model.addAttribute("pictures", pictures.find(user.id(), PictureOwner.tour(id), tour.coordinates()));
		model.addAttribute("nights", TourExport.lodgingNames(tour));
		Settings rules = settings.get(user.id());
		model.addAttribute("speed", speed(user, tour));
		addClimbs(tour.coordinates(), rules, model);
		return toursPage("tour", user, model);
	}

	/** They cover the list of the ridden tours, which is there again after closing them. */
	@GetMapping("/erfolge")
	String achievements(@AuthenticationPrincipal SignedInUser user, Model model) {
		model.addAttribute("achievements", true);
		return recordings(user, model);
	}

	/** The rides along a tour. The page loads them afterwards, because all lines may have to be compared for that. */
	@GetMapping("/touren/{id}/fahrten")
	String ridesOfTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		own.tour(user, id);
		List<Long> rides = overview.ridesByTour(user.id()).getOrDefault(id, List.of());
		model.addAttribute("rides", recordings.findAll(user.id()).stream().filter(ride -> rides.contains(ride.id())).toList());
		return "fragments/tours :: rides";
	}

	@GetMapping("/aufzeichnungen/{id}")
	String recording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		Recording recording = own.recording(user, id);
		Settings rules = settings.get(user.id());
		model.addAttribute("recording", recording);
		model.addAttribute("changeable", !user.isDemo());
		ShareController.addShare(shares, user, Share.Target.recording(id), recording.coordinates(), model);
		model.addAttribute("pictures", pictures.find(user.id(), PictureOwner.recording(id), recording.coordinates()));
		model.addAttribute("ride", RideTimes.of(recording.coordinates(), recording.times())
			.map(times -> RideView.of(times, recording.distanceMeters(), Duration.ofMinutes(rules.pauseMinutes())))
			.orElse(null));
		addClimbs(recording.coordinates(), rules, model);
		return toursPage("recording", user, model);
	}

	/** The tours that a ride followed, loaded afterwards like the rides of a tour. */
	@GetMapping("/aufzeichnungen/{id}/touren")
	String toursOfRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, Model model) {
		own.recording(user, id);
		Map<Long, List<Long>> rides = overview.ridesByTour(user.id());
		model.addAttribute("plans", tours.findAll(user.id()).stream()
			.filter(tour -> rides.getOrDefault(tour.id(), List.of()).contains(id))
			.toList());
		return "fragments/tours :: plans";
	}

	static void addClimbs(List<Coordinate> line, Settings rules, Model model) {
		ElevationProfile profile = ElevationProfile.of(line);
		model.addAttribute("steepest", profile.steepest().orElse(null));
		model.addAttribute("climbs",
			profile.climbs(rules.climbMinLengthMeters(), rules.climbMinGradientPercent() / 100));
	}

	/** @param content name of the fragment in tours.html */
	private String toursPage(String content, SignedInUser user, Model model) {
		model.addAttribute("content", content);
		return page.show("tours", user, model);
	}

	@GetMapping("/import")
	String importForm(@AuthenticationPrincipal SignedInUser user, Model model) {
		return page.show("import", user, model);
	}

	@GetMapping("/import/komoot")
	String komootExport(@AuthenticationPrincipal SignedInUser user, Model model) {
		return user.isDemo() ? "redirect:/import" : page.show("komoot-export", user, model);
	}

	/** Only the browser knows the tours in the folder, and forgets them when the page is loaded again. */
	@GetMapping("/import/komoot/touren")
	String komootTours() {
		return "redirect:/import";
	}

	@GetMapping("/einstellungen")
	String settings(@AuthenticationPrincipal SignedInUser user, Model model) {
		return page.show("settings", user, model);
	}

	@GetMapping("/einstellungen/karte")
	String mapSettings(@AuthenticationPrincipal SignedInUser user, Model model) {
		return page.show("map-settings", user, model);
	}

	@GetMapping("/einstellungen/touren")
	String tourSettings(@AuthenticationPrincipal SignedInUser user, Model model) {
		return page.show("tour-settings", user, model);
	}

	/** The former address, somebody may have a bookmark. */
	@GetMapping("/einstellungen/allgemein")
	String generalSettings() {
		return "redirect:/einstellungen/touren";
	}

	@GetMapping("/einstellungen/fahrrad")
	String equipment(@AuthenticationPrincipal SignedInUser user, Model model) {
		return page.show("equipment", user, model);
	}

	/** Only if this server has a page for it. */
	@GetMapping("/einstellungen/unterstuetzen")
	String support(@AuthenticationPrincipal SignedInUser user, Model model) {
		if (!properties.support().isAvailable()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return page.show("support", user, model);
	}

	@GetMapping("/einstellungen/hilfe")
	String help(@AuthenticationPrincipal SignedInUser user, Model model) {
		// without those that wait for their first import
		model.addAttribute("regions", regions.findAll().stream().filter(region -> region.importedAt() != null).toList());
		model.addAttribute("routingData", routingData.period().orElse(null));
		model.addAttribute("searchDataFrom", places.dataFrom().orElse(null));
		return page.show("help", user, model);
	}

	/**
	 * @param types one for each file
	 * @param bikes one for each file
	 * @param name  for a single file, null to use the name in the file
	 */
	@PostMapping("/touren/import")
	String importFiles(@AuthenticationPrincipal SignedInUser user, @RequestParam List<MultipartFile> files, @RequestParam List<ImportType> types,
					   @RequestParam List<Bike> bikes, @RequestParam(required = false) @Nullable String name,
					   RedirectAttributes redirect) {
		if (files.size() != types.size() || files.size() != bikes.size() || (name != null && files.size() > 1)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		List<Upload> uploads = IntStream.range(0, files.size())
			.mapToObj(i -> new Upload(Uploads.fileName(files.get(i)), files.get(i).getSize(), files.get(i), types.get(i), bikes.get(i)))
			.toList();
		ImportResult result = importService.importFiles(user.id(), uploads, name == null ? null : validName(name));
		redirect.addFlashAttribute("importResult", result);
		boolean ridden = result.tours().isEmpty()
			&& (!result.recordings().isEmpty() || types.contains(ImportType.RIDDEN));
		String list = ridden ? "/aufzeichnungen" : "/touren";
		List<Long> imported = ridden ? result.recordings() : result.tours();
		boolean single = files.size() == 1 && imported.size() == 1 && result.duplicates() == 0;
		return "redirect:" + (single ? list + "/" + imported.getFirst() : list);
	}

	/** The bike of a planned route belongs to its profile. */
	@PostMapping("/touren/{id}/details")
	String changeTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam String name,
					  @RequestParam(required = false) @Nullable Bike bike) {
		Tour tour = own.changeableTour(user, id);
		String newName = validName(name);
		if (bike != null && tour.mode() != RouteMode.IMPORTED) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		tours.rename(user.id(), id, newName);
		if (bike != null) {
			tours.changeBike(user.id(), id, bike);
		}
		return "redirect:/touren/" + id;
	}

	@PostMapping("/aufzeichnungen/{id}/details")
	String changeRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam String name,
						   @RequestParam Bike bike) {
		Recording recording = own.changeableRecording(user, id);
		recordings.rename(user.id(), id, validName(name));
		// the heatmap has to be drawn again
		if (bike != recording.bike()) {
			recordings.changeBike(user.id(), id, bike);
		}
		return "redirect:/aufzeichnungen/" + id;
	}

	private static String validName(String name) {
		if (name.isBlank() || name.length() > Tour.MAX_NAME_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		return name.strip();
	}

	@PostMapping("/touren/{id}/delete")
	String deleteTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		tours.delete(user.id(), own.changeableTour(user, id).id());
		return "redirect:/touren";
	}

	@PostMapping("/aufzeichnungen/{id}/delete")
	String deleteRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		recordings.delete(user.id(), own.changeableRecording(user, id).id());
		return "redirect:/aufzeichnungen";
	}
}
