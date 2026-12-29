package de.wegelust.web;

import de.wegelust.WegelustProperties;
import de.wegelust.analysis.ElevationProfile;
import de.wegelust.analysis.RideTimes;
import de.wegelust.fit.FitCourse;
import de.wegelust.geo.Coordinate;
import de.wegelust.gpx.Gpx;
import de.wegelust.gpx.GpxImportService;
import de.wegelust.gpx.GpxImportService.ImportResult;
import de.wegelust.gpx.GpxImportService.ImportType;
import de.wegelust.gpx.GpxPlace;
import de.wegelust.gpx.PoiPlaces;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.Waypoint;
import de.wegelust.settings.RememberedRepository;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.tour.TourRepository;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import java.util.stream.Stream;

@Controller
class PageController {

	private final WegelustProperties properties;
	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final TourOverviewService overview;
	private final GpxImportService importService;
	private final SettingsRepository settings;
	private final RememberedRepository remembered;
	private final JsonMapper mapper;
	private final ImportMap importMap;
	private final Version version;

	PageController(WegelustProperties properties, TourRepository tours, RecordingRepository recordings,
				   TourOverviewService overview, GpxImportService importService, SettingsRepository settings,
				   RememberedRepository remembered, JsonMapper mapper, ImportMap importMap, Version version) {
		this.properties = properties;
		this.tours = tours;
		this.recordings = recordings;
		this.overview = overview;
		this.importService = importService;
		this.settings = settings;
		this.remembered = remembered;
		this.mapper = mapper;
		this.importMap = importMap;
		this.version = version.orHead();
	}

	/** The page contains what the user has chosen last. The back button must not bring back an older choice. */
	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/")
	String planner(Model model) {
		return page("planner", model);
	}

	@GetMapping("/touren/{id}/bearbeiten")
	String planner(@PathVariable long id, Model model) {
		// an imported route has no waypoints that could be changed
		return find(id).mode() == RouteMode.IMPORTED ? "redirect:/touren/" + id : planner(model);
	}

	@GetMapping("/touren/{id}/gpx")
	ResponseEntity<byte[]> export(@PathVariable long id) {
		Tour tour = find(id);
		return download(tour.name(), Gpx.write(tour.name(), tour.coordinates(), places(tour)));
	}

	/** A course for Garmin devices. */
	@GetMapping("/touren/{id}/fit")
	ResponseEntity<byte[]> exportCourse(@PathVariable long id) {
		Tour tour = find(id);
		return download(tour.name(), ".fit", "application/vnd.ant.fit",
			FitCourse.write(tour.name(), tour.coordinates(), places(tour), speed(tour), Instant.now()));
	}

	private static List<GpxPlace> places(Tour tour) {
		return Stream.concat(tour.pois().stream().map(PoiPlaces::toPlace), lodgings(tour)).toList();
	}

	/** The usual one of the bike, unless the tour has its own. */
	private double speed(Tour tour) {
		return tour.speed() == null ? settings.get().speed(tour.bike()) : tour.speed();
	}

	/** Where a trip of several days stays overnight, so that a navigation device can show it. */
	private static Stream<GpxPlace> lodgings(Tour tour) {
		return tour.days().stream().filter(day -> day.nights() > 0).map(day -> {
			Waypoint waypoint = tour.waypoints().get(day.waypoint());
			return tour.waypointPois().stream().filter(poi -> poi.id().equals(waypoint.poiId())).findFirst()
				.map(PoiPlaces::toPlace)
				.orElseGet(() -> new GpxPlace(waypoint.label() == null ? "Übernachtung" : waypoint.label(), null, "Lodging",
					null, waypoint.toCoordinate()));
		});
	}

	/** The uploaded file, because it contains more than Wegelust reads from it. */
	@GetMapping("/aufzeichnungen/{id}/gpx")
	ResponseEntity<byte[]> exportRecording(@PathVariable long id) {
		Recording recording = findRecording(id);
		return download(recording.name(), recordings.findGpx(id)
			.orElseGet(() -> Gpx.write(recording.name(), recording.coordinates(), List.of())));
	}

	private static ResponseEntity<byte[]> download(String name, byte[] gpx) {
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
	String tours(Model model) {
		model.addAttribute("tours", tours.findAll());
		model.addAttribute("ridesByTour", overview.ridesByTour());
		return toursPage("planned", model);
	}

	@GetMapping("/aufzeichnungen")
	String recordings(Model model) {
		model.addAttribute("months", RideMonth.group(recordings.findAll(), properties.timeZone()));
		return toursPage("ridden", model);
	}

	@GetMapping("/touren/{id}")
	String tour(@PathVariable long id, Model model) {
		Tour tour = find(id);
		List<Long> rides = overview.ridesByTour().getOrDefault(id, List.of());
		model.addAttribute("tour", tour);
		model.addAttribute("nights", lodgings(tour).map(GpxPlace::name).toList());
		model.addAttribute("rides", recordings.findAll().stream().filter(ride -> rides.contains(ride.id())).toList());
		Settings rules = settings.get();
		model.addAttribute("speed", speed(tour));
		addClimbs(tour.coordinates(), rules, model);
		return toursPage("tour", model);
	}

	@GetMapping("/aufzeichnungen/{id}")
	String recording(@PathVariable long id, Model model) {
		Recording recording = findRecording(id);
		Settings rules = settings.get();
		model.addAttribute("recording", recording);
		model.addAttribute("ride", RideTimes.of(recording.coordinates(), recording.times())
			.map(times -> RideView.of(times, recording.distanceMeters(), Duration.ofMinutes(rules.pauseMinutes())))
			.orElse(null));
		Map<Long, List<Long>> rides = overview.ridesByTour();
		model.addAttribute("plans", tours.findAll().stream()
			.filter(tour -> rides.getOrDefault(tour.id(), List.of()).contains(id))
			.toList());
		addClimbs(recording.coordinates(), rules, model);
		return toursPage("recording", model);
	}

	private static void addClimbs(List<Coordinate> line, Settings rules, Model model) {
		ElevationProfile profile = ElevationProfile.of(line);
		model.addAttribute("steepest", profile.steepest().orElse(null));
		model.addAttribute("climbs",
			profile.climbs(rules.climbMinLengthMeters(), rules.climbMinGradientPercent() / 100));
	}

	/** @param content name of the fragment in tours.html */
	private String toursPage(String content, Model model) {
		model.addAttribute("content", content);
		return page("tours", model);
	}

	@GetMapping("/import")
	String importForm(Model model) {
		return page("import", model);
	}

	@GetMapping("/einstellungen")
	String settings(Model model) {
		return page("settings", model);
	}

	@GetMapping("/einstellungen/allgemein")
	String generalSettings(Model model) {
		return page("general", model);
	}

	@GetMapping("/einstellungen/fahrrad")
	String equipment(Model model) {
		return page("equipment", model);
	}

	@GetMapping("/einstellungen/hilfe")
	String help(Model model) {
		return page("help", model);
	}

	/** Planner, tours, import, settings and their pages are views of the same page, so that the map stays when switching between them. */
	private String page(String view, Model model) {
		model.addAttribute("map", properties.map());
		model.addAttribute("view", view);
		model.addAttribute("settings", settings.get());
		model.addAttribute("defaults", Settings.DEFAULTS);
		model.addAttribute("remembered", mapper.writeValueAsString(remembered.get()));
		model.addAttribute("version", version);
		model.addAttribute("importMap", importMap.imports());
		return "planner";
	}

	/**
	 * @param types one for each file
	 * @param bikes one for each file
	 * @param name  for a single file, null to use the name in the file
	 */
	@PostMapping("/touren/import")
	String importFiles(@RequestParam List<MultipartFile> files, @RequestParam List<ImportType> types,
					   @RequestParam List<Bike> bikes, @RequestParam(required = false) @Nullable String name,
					   RedirectAttributes redirect) {
		if (files.size() != types.size() || files.size() != bikes.size() || (name != null && files.size() > 1)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		ImportResult result = importService.importFiles(files, types, bikes, name == null ? null : validName(name));
		redirect.addFlashAttribute("importResult", result);
		boolean ridden = result.tours().isEmpty()
			&& (!result.recordings().isEmpty() || types.contains(ImportType.RIDDEN));
		String list = ridden ? "/aufzeichnungen" : "/touren";
		List<Long> imported = ridden ? result.recordings() : result.tours();
		boolean single = files.size() == 1 && imported.size() == 1 && result.duplicates() == 0;
		return "redirect:" + (single ? list + "/" + imported.getFirst() : list);
	}

	@PostMapping("/touren/{id}/name")
	String renameTour(@PathVariable long id, @RequestParam String name) {
		tours.rename(find(id).id(), validName(name));
		return "redirect:/touren/" + id;
	}

	@PostMapping("/aufzeichnungen/{id}/name")
	String renameRecording(@PathVariable long id, @RequestParam String name) {
		recordings.rename(findRecording(id).id(), validName(name));
		return "redirect:/aufzeichnungen/" + id;
	}

	/** The bike of a planned route belongs to its profile. */
	@PostMapping("/touren/{id}/bike")
	String changeBikeOfTour(@PathVariable long id, @RequestParam Bike bike) {
		if (find(id).mode() != RouteMode.IMPORTED) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		tours.changeBike(id, bike);
		return "redirect:/touren/" + id;
	}

	@PostMapping("/aufzeichnungen/{id}/bike")
	String changeBikeOfRecording(@PathVariable long id, @RequestParam Bike bike) {
		recordings.changeBike(findRecording(id).id(), bike);
		return "redirect:/aufzeichnungen/" + id;
	}

	private static String validName(String name) {
		if (name.isBlank() || name.length() > 200) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		return name.strip();
	}

	@PostMapping("/aufzeichnungen/{id}/plan")
	String planFromRecording(@PathVariable long id) {
		return "redirect:/touren/" + importService.planFrom(findRecording(id));
	}

	@PostMapping("/touren/{id}/delete")
	String deleteTour(@PathVariable long id) {
		tours.delete(id);
		return "redirect:/touren";
	}

	@PostMapping("/aufzeichnungen/{id}/delete")
	String deleteRecording(@PathVariable long id) {
		recordings.delete(id);
		return "redirect:/aufzeichnungen";
	}

	private Recording findRecording(long id) {
		return recordings.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private Tour find(long id) {
		return tours.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}
}
