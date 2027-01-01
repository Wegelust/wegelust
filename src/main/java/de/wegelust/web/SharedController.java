package de.wegelust.web;

import de.wegelust.WegelustProperties;
import de.wegelust.analysis.Climb;
import de.wegelust.analysis.RideTimes;
import de.wegelust.export.TourExport;
import de.wegelust.geo.Coordinate;
import de.wegelust.gpx.Gpx;
import de.wegelust.picture.Picture;
import de.wegelust.picture.PictureOwner;
import de.wegelust.picture.PictureService;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.TripDay;
import de.wegelust.routing.Waypoint;
import de.wegelust.settings.MapSettings;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.share.HiddenAreas;
import de.wegelust.share.Share;
import de.wegelust.share.ShareRepository;
import de.wegelust.share.VisibleLine;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourRepository;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * What everybody sees who knows the link to a tour or a ride. Nothing here may tell who has shared it, when a ride began, or
 * where a hidden start or end is.
 */
@Controller
class SharedController {

	private final ShareRepository shares;
	private final HiddenAreas hidden;
	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final PictureService pictures;
	private final SettingsRepository settings;
	private final LineAnalysis analyses;
	private final WegelustProperties properties;
	private final ImportMap importMap;

	SharedController(ShareRepository shares, HiddenAreas hidden, TourRepository tours, RecordingRepository recordings, PictureService pictures,
					 SettingsRepository settings, LineAnalysis analyses, WegelustProperties properties, ImportMap importMap) {
		this.shares = shares;
		this.hidden = hidden;
		this.tours = tours;
		this.recordings = recordings;
		this.pictures = pictures;
		this.settings = settings;
		this.analyses = analyses;
		this.properties = properties;
		this.importMap = importMap;
	}

	/** A link that has ended must not work any longer in any browser, that is also why pictures are not kept. */
	@ModelAttribute
	void neverCache(HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
	}

	@GetMapping("/geteilt/{token}")
	String page(@PathVariable String token, Model model, HttpServletResponse response) {
		Shared shared = find(token).orElse(null);
		if (shared == null) {
			response.setStatus(HttpStatus.NOT_FOUND.value());
			return "shared-ended";
		}
		Settings rules = settings.get(shared.share.userId());
		Tour tour = shared.tour;
		Recording ride = shared.recording;
		VisibleLine line = shared.line;
		model.addAttribute("path", shared.share.path());
		model.addAttribute("map", properties.map());
		model.addAttribute("mapSettings", MapSettings.DEFAULTS);
		model.addAttribute("importMap", importMap.imports());
		model.addAttribute("settings", rules);
		model.addAttribute("name", shared.name());
		model.addAttribute("previewTitle", shared.name());
		model.addAttribute("tour", tour);
		model.addAttribute("startedAt", ride == null ? null : ride.startedAt());
		model.addAttribute("bike", tour == null ? ride.bike() : tour.bike());
		// only shown for mountain bikes
		model.addAttribute("hasTrails", (tour == null ? ride.bike() : tour.bike()) == Bike.MTB
			&& shared.surfaces().stream().anyMatch(section -> section.trail() != null));
		model.addAttribute("distance", shared.distance());
		model.addAttribute("ascent", shared.ascent());
		model.addAttribute("placeCount", 0);
		if (tour == null) {
			model.addAttribute("rideSpeed", RideTimes.of(ride.coordinates(), ride.times())
				.map(times -> RideView.of(times, ride.distanceMeters(), Duration.ofMinutes(rules.pauseMinutes())).kilometersPerHour())
				.orElse(null));
		} else {
			List<TripDay> days = line.days(tour.days());
			model.addAttribute("speed", tour.speed() == null ? rules.speed(tour.bike()) : tour.speed());
			model.addAttribute("days", days);
			model.addAttribute("nights", nights(tour, days, line));
			model.addAttribute("placeCount", tour.pois().stream().filter(poi -> line.mayShow(position(poi))).count());
		}
		PageController.addClimbs(line.coordinates(), rules, model);
		model.addAttribute("pictures", shared.share.showPictures() ? picturesOf(shared) : List.of());
		return "shared";
	}

	/** The name of the lodging after each day, null if there is none or if it is hidden. */
	private static List<@Nullable String> nights(Tour tour, List<TripDay> days, VisibleLine line) {
		List<String> names = TourExport.lodgingNames(tour);
		List<TripDay> stays = tour.days().stream().filter(day -> day.nights() > 0).toList();
		return days.stream().map(day -> {
			int stay = IntStream.range(0, stays.size()).filter(i -> stays.get(i).waypoint() == day.waypoint()).findFirst().orElse(-1);
			return stay == -1 || !line.mayShow(tour.waypoints().get(day.waypoint()).toCoordinate()) ? null : names.get(stay);
		}).toList();
	}

	private List<Picture> picturesOf(Shared shared) {
		return pictures.find(shared.share.userId(), shared.pictureOwner(), shared.line.coordinates()).stream()
			.filter(picture -> mayShow(picture, shared.line)).toList();
	}

	/** Those from a hidden start or end may show the house. Nobody knows that of pictures without a position, the owner is told so. */
	private static boolean mayShow(Picture picture, VisibleLine line) {
		return picture.lon() == null || picture.lat() == null || line.mayShow(new Coordinate(picture.lon(), picture.lat()));
	}

	@GetMapping("/geteilt/{token}/daten")
	@ResponseBody
	SharedLine line(@PathVariable String token) {
		Shared shared = get(token);
		VisibleLine line = shared.line;
		LineAnalysis.Result analysis = analyses.of(shared.share.userId(), line.coordinates());
		Tour tour = shared.tour;
		List<RememberedPoi> places = tour == null ? List.of()
			: tour.pois().stream().filter(poi -> line.mayShow(position(poi))).toList();
		return new SharedLine(LineJson.toArrays(line.coordinates()), shared.distance(), shared.ascent(), analysis.climbs(),
			shared.surfaces(),
			places, tour == null ? List.of() : stops(tour, line), !shared.share.showStart(), !shared.share.showEnd());
	}

	/** The places the tour leads to, and where it stays overnight. Other waypoints are private, their name may be an address. */
	private static List<Stop> stops(Tour tour, VisibleLine line) {
		return IntStream.range(1, Math.max(1, tour.waypoints().size())).mapToObj(i -> {
			Waypoint waypoint = tour.waypoints().get(i);
			RememberedPoi poi = tour.waypointPois().stream().filter(place -> place.id().equals(waypoint.poiId())).findFirst().orElse(null);
			int nights = tour.days().stream().filter(day -> day.waypoint() == i).mapToInt(TripDay::nights).findFirst().orElse(0);
			return (poi == null && nights == 0) || !line.mayShow(waypoint.toCoordinate()) ? null
				: new Stop(poi, poi == null ? waypoint.label() : null, nights, waypoint.lon(), waypoint.lat());
		}).filter(Objects::nonNull).toList();
	}

	private static Coordinate position(RememberedPoi poi) {
		return new Coordinate(poi.lon(), poi.lat());
	}

	/** Nothing but the line, never the uploaded file. That contains times, and may contain values such as the power. */
	@GetMapping("/geteilt/{token}/gpx")
	ResponseEntity<byte[]> gpx(@PathVariable String token) {
		Shared shared = get(token);
		return PageController.download(shared.name(), Gpx.write(shared.name(), shared.line.coordinates(), List.of()));
	}

	@GetMapping("/geteilt/{token}/bilder/{picture}")
	ResponseEntity<byte[]> picture(@PathVariable String token, @PathVariable long picture) {
		return picture(token, picture, false);
	}

	@GetMapping("/geteilt/{token}/bilder/{picture}/klein")
	ResponseEntity<byte[]> thumbnail(@PathVariable String token, @PathVariable long picture) {
		return picture(token, picture, true);
	}

	private ResponseEntity<byte[]> picture(String token, long picture, boolean thumbnail) {
		return find(token).filter(shared -> shared.share.showPictures())
			.flatMap(shared -> pictures.findContent(shared.share.userId(), shared.pictureOwner(), picture, thumbnail,
				candidate -> mayShow(candidate, shared.line)))
			.map(content -> ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(content))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private Shared get(String token) {
		return find(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	/** Also empty if the tour has been changed since then, and is too short now to hide its start or end. */
	private Optional<Shared> find(String token) {
		return shares.findByToken(token).flatMap(share -> share.tourId() == null
			? recordings.findById(share.userId(), Objects.requireNonNull(share.recordingId()))
			.flatMap(ride -> hidden.cut(share.userId(), ride.coordinates(), share.options())
				.map(line -> new Shared(share, null, ride, line.evenly(ride.times()))))
			: tours.findById(share.userId(), share.tourId())
			.flatMap(tour -> hidden.cut(share.userId(), tour.coordinates(), share.options())
				// an imported tour may have been ridden by somebody
				.map(line -> new Shared(share, tour, null, tour.mode() == RouteMode.IMPORTED ? line.evenly(List.of()) : line))));
	}

	private static PictureOwner ownerOf(Share share) {
		return share.tourId() == null ? PictureOwner.recording(Objects.requireNonNull(share.recordingId())) : PictureOwner.tour(share.tourId());
	}

	/** Either a tour or a ride. */
	private record Shared(Share share, @Nullable Tour tour, @Nullable Recording recording, VisibleLine line) {

		String name() {
			return tour == null ? recording.name() : tour.name();
		}

		double distance() {
			return line.distance(tour == null ? recording.distanceMeters() : tour.distanceMeters());
		}

		double ascent() {
			return line.ascent(tour == null ? recording.ascentMeters() : tour.ascentMeters());
		}

		List<SurfaceSection> surfaces() {
			return line.surfaces(tour == null ? recording.surfaces() : tour.surfaces());
		}

		PictureOwner pictureOwner() {
			return ownerOf(share);
		}
	}

	record SharedLine(List<double[]> coordinates, double distanceMeters, double ascentMeters, List<Climb> climbs,
					  List<SurfaceSection> surfaces, List<RememberedPoi> places, List<Stop> stops,
					  boolean startHidden, boolean endHidden) {
	}

	/**
	 * @param place null for a lodging that is nothing but a name
	 * @param label only without a place
	 * @param nights 0 if the tour only passes it
	 */
	record Stop(@Nullable RememberedPoi place, @Nullable String label, int nights, double lon, double lat) {
	}
}
