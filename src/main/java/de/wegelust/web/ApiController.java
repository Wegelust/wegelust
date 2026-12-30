package de.wegelust.web;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.wegelust.analysis.Climb;
import de.wegelust.analysis.ElevationProfile;
import de.wegelust.analysis.Slope;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.gpx.GpxImportService;
import de.wegelust.gpx.StorageUsage;
import de.wegelust.heatmap.HeatmapService;
import de.wegelust.highlight.Highlight;
import de.wegelust.highlight.HighlightRepository;
import de.wegelust.poi.PoiService;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteFollower;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.TripDay;
import de.wegelust.routing.Waypoint;
import de.wegelust.search.Search;
import de.wegelust.search.SearchQueue;
import de.wegelust.settings.Remembered;
import de.wegelust.settings.MapSettings;
import de.wegelust.settings.RememberedRepository;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.suggestion.Criteria;
import de.wegelust.suggestion.SuggestionService;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.trip.TripCriteria;
import de.wegelust.trip.TripService;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

@RestController
@RequestMapping("/api")
class ApiController {

	/** Enough for a trip of three weeks with supplies. */
	private static final int MAX_WAYPOINTS = 300;

	private static final int MAX_NAME_LENGTH = 200;
	private static final int MAX_CALCULATIONS = 2;
	private static final int MAX_WAITING = 8;
	private static final Duration CALCULATION_WAIT = Duration.ofSeconds(20);

	/** Forgotten when nothing uses them any longer. */
	private final Cache<Long, Semaphore> calculations = Caffeine.newBuilder().weakValues().build();
	private final RouteService routes;
	private final TourRepository tours;
	private final TourOverviewService overview;
	private final RecordingRepository recordings;
	private final HeatmapService heatmap;
	private final PoiService pois;
	private final SuggestionService suggestions;
	private final TripService trips;
	private final SettingsRepository settings;
	private final RememberedRepository remembered;
	private final GpxImportService importService;
	private final SearchQueue searches;
	private final StorageUsage storage;
	private final HighlightRepository highlights;
	private final RouteFollower follower;

	ApiController(RouteService routes, TourRepository tours, TourOverviewService overview,
				  RecordingRepository recordings, HeatmapService heatmap, PoiService pois,
				  SuggestionService suggestions, TripService trips, SettingsRepository settings,
				  RememberedRepository remembered, GpxImportService importService, SearchQueue searches,
				  StorageUsage storage, HighlightRepository highlights, RouteFollower follower) {
		this.routes = routes;
		this.tours = tours;
		this.overview = overview;
		this.recordings = recordings;
		this.heatmap = heatmap;
		this.pois = pois;
		this.suggestions = suggestions;
		this.trips = trips;
		this.settings = settings;
		this.remembered = remembered;
		this.importService = importService;
		this.searches = searches;
		this.storage = storage;
		this.highlights = highlights;
		this.follower = follower;
	}

	@PostMapping("/routes")
	RouteResponse calculate(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody RouteRequest request) {
		Route route = calculate(user, request.waypoints(), request.mode(), request.profile());
		return new RouteResponse(toArrays(route.coordinates()), route.distanceMeters(), route.ascentMeters(),
			route.waypointDistances(), route.legAscents(), steepest(route.coordinates()), slopes(route.coordinates()),
			climbs(user, route.coordinates()));
	}

	private Route calculate(SignedInUser user, List<Waypoint> waypoints, RouteMode mode, BikeProfile profile) {
		return calculate(user, () -> routes.calculate(waypoints, mode, profile));
	}

	/** Only some at the same time for each user, so that nobody occupies BRouter. */
	private <T> T calculate(SignedInUser user, Supplier<T> calculation) {
		Semaphore running = calculations.get(user.id(), _ -> new Semaphore(MAX_CALCULATIONS, true));
		try {
			// those who wait occupy a thread of the server
			if (running.getQueueLength() >= MAX_WAITING || !running.tryAcquire(CALCULATION_WAIT.toSeconds(), TimeUnit.SECONDS)) {
				throw RoutingException.unavailable("Es laufen noch andere Berechnungen von dir. Versuche es gleich noch einmal.", null);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw RoutingException.unavailable("Die Berechnung wurde abgebrochen.", e);
		}
		try {
			return calculation.get();
		} finally {
			running.release();
		}
	}

	@GetMapping("/tours/{id}")
	TourResponse tour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Tour tour = find(user, id);
		List<Highlight> found = highlights.findByTour(user.id(), id);
		// a waypoint can be a highlight, the others are next to the route
		List<Object> passed = Stream.<Object>concat(tour.waypointPois().stream(),
			HighlightBody.of(found.stream().filter(highlight -> tour.passes(highlight.id())).toList()).stream()).toList();
		return new TourResponse(tour.id(), tour.name(), tour.mode(), tour.profile(), tour.waypoints(),
			tour.pois(), passed, HighlightBody.of(found.stream().filter(highlight -> !tour.passes(highlight.id())).toList()),
			toArrays(tour.coordinates()), tour.distanceMeters(), tour.ascentMeters(),
			steepest(tour.coordinates()), slopes(tour.coordinates()), climbs(user, tour.coordinates()), tour.limits(), tour.speed());
	}

	/** The simplified lines of all tours, those on top have the highest order. */
	@GetMapping("/tours/lines")
	Map<String, Object> tourLines(@AuthenticationPrincipal SignedInUser user) {
		List<TourOverviewService.Line> lines = overview.lines(user.id());
		Map<Long, String> names = tours.findAll(user.id()).stream().collect(toMap(TourSummary::id, TourSummary::name));
		List<Map<String, Object>> features = IntStream.range(0, lines.size())
			.<Map<String, Object>>mapToObj(order -> Map.of(
				"type", "Feature",
				"id", lines.get(order).id(),
				"properties", Map.of("color", lines.get(order).color(), "order", order,
					"name", names.getOrDefault(lines.get(order).id(), "")),
				"geometry", lineString(lines.get(order).coordinates())))
			.toList();
		return Map.of("type", "FeatureCollection", "features", features);
	}

	/** The simplified lines of all rides, only one for those along the same way. The newest ride comes first. */
	@GetMapping("/recordings/lines")
	Map<String, Object> recordingLines(@AuthenticationPrincipal SignedInUser user) {
		List<RecordingSummary> summaries = recordings.findAll(user.id());
		List<TourOverviewService.RideLine> lines = overview.rideLines(user.id());
		List<Map<String, Object>> features = IntStream.range(0, lines.size())
			.<Map<String, Object>>mapToObj(order -> {
				TourOverviewService.Line line = lines.get(order).line();
				List<RecordingSummary> rides = summaries.stream()
					.filter(ride -> lines.get(order).rides().contains(ride.id()))
					.toList();
				return Map.of(
					"type", "Feature",
					"id", line.id(),
					"properties", Map.of("color", line.color(), "order", order,
						"name", rides.isEmpty() ? "" : rides.getFirst().name(),
						"rides", rides.stream().map(RecordingSummary::id).toList()),
					"geometry", lineString(line.coordinates()));
			})
			.toList();
		return Map.of("type", "FeatureCollection", "features", features);
	}

	@GetMapping("/recordings/{id}")
	RecordingResponse recording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		return new RecordingResponse(toArrays(recordings.findById(user.id(), id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)).coordinates()), HighlightBody.of(highlights.findByRecording(user.id(), id)));
	}

	/** A new route along an imported one, which itself can not be changed. Nothing is stored. */
	@PostMapping("/tours/{id}/draft")
	DraftResponse draftFromTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Tour tour = find(user, id);
		if (tour.mode() != RouteMode.IMPORTED) {
			throw new IllegalArgumentException("Only an imported route has no waypoints");
		}
		// both are in the same list
		String name = tour.name() + " (neu)";
		return draft(user, name.length() > MAX_NAME_LENGTH ? tour.name() : name, tour.bike(), tour.coordinates(), tour.pois(),
			highlights.findByTour(user.id(), id));
	}

	/** A new route along a ride. */
	@PostMapping("/recordings/{id}/draft")
	DraftResponse draftFromRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Recording recording = recordings.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		return draft(user, recording.name(), recording.bike(), recording.coordinates(), List.of(),
			highlights.findByRecording(user.id(), id));
	}

	private DraftResponse draft(SignedInUser user, String name, Bike bike, List<Coordinate> line, List<RememberedPoi> remembered,
								List<Highlight> found) {
		BikeProfile profile = BikeProfile.toFollow(bike);
		RouteFollower.Followed followed = calculate(user, () -> follower.follow(line, profile));
		return new DraftResponse(name, followed.mode(), profile, followed.waypoints(), remembered, HighlightBody.of(found), toArrays(line));
	}

	@PostMapping("/tours")
	Map<String, Long> create(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody TourRequest request) {
		checkPlaces(request);
		storage.check(user.id());
		Route route = calculate(user, request.waypoints(), request.mode(), request.profile());
		long id = tours.insert(user.id(), request.name().strip(), request.mode(), request.profile(),
			request.waypoints(), request.pois(), request.waypointPois(), request.limits(), request.speed(), route);
		highlights.setForTour(user.id(), id, highlightsOf(request));
		return Map.of("id", id);
	}

	@PutMapping("/tours/{id}")
	Map<String, Long> update(@AuthenticationPrincipal SignedInUser user, @PathVariable long id,
							 @Valid @RequestBody TourRequest request) {
		Tour tour = find(user, id);
		if (tour.mode() == RouteMode.IMPORTED) {
			throw new IllegalArgumentException("An imported route can not be changed");
		}
		checkPlaces(request);
		storage.check(user.id());
		Route route = calculate(user, request.waypoints(), request.mode(), request.profile());
		tours.update(user.id(), id, request.name().strip(), request.mode(), request.profile(), request.waypoints(),
			request.pois(), request.waypointPois(), request.limits(), request.speed(), route);
		highlights.setForTour(user.id(), id, highlightsOf(request));
		return Map.of("id", id);
	}

	/** Next to the route and as waypoints. */
	private static Set<String> highlightsOf(TourRequest request) {
		return Stream.concat(request.highlights().stream(), request.waypoints().stream().map(Waypoint::poiId).filter(Objects::nonNull))
			.filter(Highlight::isId).collect(toSet());
	}

	/** Otherwise a waypoint would refer to nothing. */
	private static void checkPlaces(TourRequest request) {
		Set<String> places = request.waypointPois().stream().map(RememberedPoi::id).collect(toSet());
		if (!request.waypoints().stream().map(Waypoint::poiId).filter(Objects::nonNull)
			.allMatch(id -> places.contains(id) || Highlight.isId(id))) {
			throw new IllegalArgumentException("A waypoint refers to an unknown place");
		}
	}

	/** Shows a file like a planned route before it is imported. Nothing is stored. */
	@PostMapping("/import/preview")
	ImportPreviewResponse previewImport(@AuthenticationPrincipal SignedInUser user, @RequestParam MultipartFile file) {
		GpxImportService.Preview preview = importService.preview(file);
		List<Coordinate> line = preview.coordinates();
		return new ImportPreviewResponse(preview.trackCount(), preview.name(), preview.type(), preview.bike(), preview.pois(),
			HighlightBody.of(preview.highlights()), toArrays(line), preview.distanceMeters(), preview.ascentMeters(), steepest(line), slopes(line), climbs(user, line));
	}

	@PutMapping("/settings")
	Settings updateSettings(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Settings request) {
		settings.update(user.id(), request);
		return request;
	}

	@PutMapping("/settings/map")
	MapSettings updateMapSettings(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody MapSettings request) {
		settings.updateMap(user.id(), request);
		return request;
	}

	@PutMapping("/remembered/map")
	Remembered.MapChoice rememberMap(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Remembered.MapChoice request) {
		remembered.updateMap(user.id(), request);
		return request;
	}

	@PutMapping("/remembered/start")
	Remembered.Place rememberStart(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Remembered.Place request) {
		remembered.updateStart(user.id(), request);
		return request;
	}

	@PutMapping("/remembered/trip")
	Remembered.TripForm rememberTrip(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Remembered.TripForm request) {
		remembered.updateTrip(user.id(), request);
		return request;
	}

	@GetMapping("/heatmap")
	Map<String, Object> heatmap(@AuthenticationPrincipal SignedInUser user, @RequestParam(required = false) @Nullable Bike bike) {
		List<Map<String, Object>> features = heatmap.sections(user.id(), bike).stream()
			.map(section -> Map.of(
				"type", "Feature",
				"properties", Map.of("level", section.level()),
				"geometry", lineString(section.coordinates())))
			.toList();
		return Map.of("type", "FeatureCollection", "features", features);
	}

	@PostMapping("/pois")
	PoiService.Result pois(@Valid @RequestBody PoiRequest request) {
		List<Coordinate> line = request.coordinates().stream().map(Coordinate::fromArray).toList();
		if (Geo.isTooLong(line)) {
			throw new IllegalArgumentException("The line is too long");
		}
		return pois.findAlong(line, request.types(), request.maxDistanceMeters(), request.maxGapMeters());
	}

	@PostMapping("/suggestions")
	SuggestionResponse suggestions(@AuthenticationPrincipal SignedInUser user, HttpSession session,
								   @Valid @RequestBody SuggestionRequest request) {
		SupplyRequest supply = request.supply();
		Criteria criteria = new Criteria(
			request.start().toCoordinate(), request.profile(),
			new Criteria.Target(request.distanceMeters(), request.distanceToleranceMeters()),
			request.ascentMeters() == null ? null
				: new Criteria.Target(request.ascentMeters(), request.ascentToleranceMeters()),
			request.ways(),
			supply == null ? null : new Criteria.Supply(supply.types(), supply.maxDistanceMeters(),
				supply.maxGapMeters(), supply.halfway()));
		SuggestionService.Result result = searches.run(searcher(user, session), user.isDemo(),
			search -> suggestions.suggest(user.id(), criteria, search));
		return new SuggestionResponse(result.calculated(), result.suggestions().stream()
			.map(suggestion -> new SuggestionBody(suggestion.waypoints(), toArrays(suggestion.coordinates()),
				suggestion.distanceMeters(), suggestion.ascentMeters(), suggestion.distanceFits(),
				suggestion.ascentFits(), suggestion.riddenShare(), suggestion.supply()))
			.toList(), result.supplyProblem(), result.covered());
	}

	/** Takes up to about a minute, {@link #searchProgress} tells how far it is. */
	@PostMapping("/trips")
	TripResponse trips(@AuthenticationPrincipal SignedInUser user, HttpSession session, @Valid @RequestBody TripRequest request) {
		TripSupplyRequest supply = request.supply();
		TripCriteria criteria = new TripCriteria(request.start().toCoordinate(),
			request.destination().toCoordinate(), request.profile(), request.days(), request.restDays(), request.limits(),
			new TripCriteria.Lodging(request.lodging().types(), request.lodging().maxDistanceMeters()),
			supply == null ? null
				: new Criteria.Supply(supply.types(), supply.maxDistanceMeters(), supply.maxGapMeters(), false));
		TripService.Trips result = searches.run(searcher(user, session), user.isDemo(), search -> trips.plan(criteria, search));
		TripService.Problem problem = result.problem();
		return new TripResponse(
			result.variants().stream()
				.map(variant -> new VariantBody(variant.goal(), variant.waypoints(), variant.places(),
					toArrays(variant.coordinates()), variant.distanceMeters(), variant.ascentMeters(), variant.days(),
					variant.longestGapMeters()))
				.toList(),
			problem == null ? null : new ProblemBody(problem.title(), problem.text(), problem.fittingDays(),
				problem.line() == null ? null : toArrays(problem.line())),
			result.supplyProblem(), result.covered());
	}

	/** Many people share the demo account, so there each session counts on its own. */
	private static String searcher(SignedInUser user, HttpSession session) {
		return user.isDemo() ? session.getId() : "user " + user.id();
	}

	/** Of the suggestions or trips that are calculated for this user. Empty if there is nothing. */
	@GetMapping("/searches/progress")
	Map<String, Object> searchProgress(@AuthenticationPrincipal SignedInUser user, HttpSession session) {
		Search.Progress progress = searches.progress(searcher(user, session));
		return progress == null ? Map.of() : Map.of("step", progress.step(), "done", progress.done());
	}

	@DeleteMapping("/searches")
	Map<String, Object> stopSearch(@AuthenticationPrincipal SignedInUser user, HttpSession session) {
		searches.stop(searcher(user, session));
		return Map.of();
	}

	/** Tells an open page whether its user is still signed in, or somebody else. */
	@GetMapping("/session")
	Map<String, Long> session(@AuthenticationPrincipal SignedInUser user) {
		return Map.of("user", user.id());
	}

	private static @Nullable Climb steepest(List<Coordinate> line) {
		return ElevationProfile.of(line).steepest().orElse(null);
	}

	private static List<Slope> slopes(List<Coordinate> line) {
		return ElevationProfile.of(line).slopes();
	}

	private List<Climb> climbs(SignedInUser user, List<Coordinate> line) {
		Settings rules = settings.get(user.id());
		return ElevationProfile.of(line)
			.climbs(rules.climbMinLengthMeters(), rules.climbMinGradientPercent() / 100);
	}

	private Tour find(SignedInUser user, long id) {
		return tours.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private static Map<String, Object> lineString(List<Coordinate> line) {
		return Map.of("type", "LineString", "coordinates", line.stream()
			.map(point -> new double[]{round(point.lon()), round(point.lat())})
			.toList());
	}

	private static List<double[]> toArrays(List<Coordinate> coordinates) {
		return coordinates.stream().map(Coordinate::toArray).toList();
	}

	/** Five decimals are about one meter. */
	private static double round(double degrees) {
		return Math.round(degrees * 1e5) / 1e5;
	}

	record RouteRequest(@NotNull @Size(max = MAX_WAYPOINTS) List<@Valid Waypoint> waypoints, @NotNull RouteMode mode,
						@NotNull BikeProfile profile) {
	}

	record RouteResponse(List<double[]> coordinates, double distanceMeters, double ascentMeters,
						 List<Double> waypointDistances, List<Double> legAscents, @Nullable Climb steepest, List<Slope> slopes,
						 List<Climb> climbs) {
	}

	/**
	 * @param highlights the ids of those next to the route
	 * @param limits     null unless it is a trip of several days
	 * @param speed      average in km/h, null for that of the bike
	 */
	record TourRequest(@NotBlank @Size(max = 200) String name, @NotNull RouteMode mode, @NotNull BikeProfile profile,
					   @NotNull @Size(max = MAX_WAYPOINTS) List<@Valid Waypoint> waypoints,
					   @NotNull @Size(max = 200) List<@Valid RememberedPoi> pois,
					   @NotNull @Size(max = MAX_WAYPOINTS) List<@Valid RememberedPoi> waypointPois,
					   @Nullable @Size(max = 200) List<@NotNull @Size(max = 100) String> highlights,
					   @Nullable @Valid DayLimits limits,
					   @Nullable @DecimalMin("5") @DecimalMax("60") Double speed) {

		/** Pages that were opened before there were highlights do not send any. */
		TourRequest {
			highlights = Objects.requireNonNullElse(highlights, List.of());
		}
	}

	/** @param waypointPois the places and highlights the route leads to */
	record TourResponse(long id, String name, RouteMode mode, @Nullable BikeProfile profile, List<Waypoint> waypoints,
						List<RememberedPoi> pois, List<Object> waypointPois, List<HighlightBody> highlights,
						List<double[]> coordinates,
						double distanceMeters, double ascentMeters, @Nullable Climb steepest, List<Slope> slopes, List<Climb> climbs,
						@Nullable DayLimits limits, @Nullable Double speed) {
	}

	/** @param original the line that the route follows as far as possible */
	record DraftResponse(String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints, List<RememberedPoi> pois,
						 List<HighlightBody> highlights, List<double[]> original) {
	}

	record ImportPreviewResponse(int trackCount, String name, GpxImportService.ImportType type, @Nullable Bike bike,
								 List<RememberedPoi> pois, List<HighlightBody> highlights, List<double[]> coordinates, double distanceMeters,
								 double ascentMeters, @Nullable Climb steepest, List<Slope> slopes, List<Climb> climbs) {
	}

	record RecordingResponse(List<double[]> coordinates, List<HighlightBody> highlights) {
	}

	/** @param ascentMeters null if any ascent is fine */
	record SuggestionRequest(@NotNull @Valid Waypoint start, @NotNull BikeProfile profile,
							 @Min(5_000) @Max(300_000) int distanceMeters,
							 @Min(500) @Max(100_000) int distanceToleranceMeters,
							 @Nullable @Min(0) @Max(10_000) Integer ascentMeters,
							 @Min(10) @Max(5_000) int ascentToleranceMeters,
							 @NotNull Criteria.Ways ways, @Nullable @Valid SupplyRequest supply) {
	}

	/** @param maxGapMeters null if the distance between supplies does not matter */
	record SupplyRequest(@NotNull @Size(min = 1) Set<PoiType> types, @Min(50) @Max(5000) int maxDistanceMeters,
						 @Nullable @Min(1000) @Max(300_000) Integer maxGapMeters, boolean halfway) {
	}

	/**
	 * @param calculated    number of round trips the suggestions were chosen from
	 * @param supplyProblem why supplies are missing, null if there was no problem
	 * @param covered       whether there is data about supplies everywhere, or they do not matter
	 */
	record SuggestionResponse(int calculated, List<SuggestionBody> suggestions,
							  SuggestionService.@Nullable SupplyProblem supplyProblem, boolean covered) {
	}

	record SuggestionBody(List<Waypoint> waypoints, List<double[]> coordinates, double distanceMeters,
						  double ascentMeters, boolean distanceFits, boolean ascentFits, @Nullable Double riddenShare,
						  SuggestionService.@Nullable SupplyResult supply) {
	}

	/** @param days including the days of rest */
	record TripRequest(@NotNull @Valid Waypoint start, @NotNull @Valid Waypoint destination, @NotNull BikeProfile profile,
					   @Min(2) @Max(21) int days, @Min(0) @Max(19) int restDays, @NotNull @Valid DayLimits limits,
					   @NotNull @Valid LodgingRequest lodging, @Nullable @Valid TripSupplyRequest supply) {
	}

	record LodgingRequest(@NotNull @Size(min = 1) Set<PoiType> types, @Min(50) @Max(5000) int maxDistanceMeters) {
	}

	record TripSupplyRequest(@NotNull @Size(min = 1) Set<PoiType> types, @Min(50) @Max(5000) int maxDistanceMeters,
							 @Min(5000) @Max(300_000) int maxGapMeters) {
	}

	/**
	 * @param supplyProblem why supplies are missing, null if there was no problem
	 * @param covered       whether there is data about supplies everywhere, or they do not matter
	 */
	record TripResponse(List<VariantBody> variants, @Nullable ProblemBody problem, @Nullable String supplyProblem, boolean covered) {
	}

	record VariantBody(TripService.Goal goal, List<Waypoint> waypoints, List<PoiService.Poi> places,
					   List<double[]> coordinates, double distanceMeters, double ascentMeters, List<TripDay> days,
					   @Nullable Double longestGapMeters) {
	}

	record ProblemBody(String title, String text, @Nullable Integer fittingDays, @Nullable List<double[]> line) {
	}

	record PoiRequest(@NotNull @Size(min = 2, max = 200_000) List<double[]> coordinates,
					  @NotNull @Size(min = 1) Set<PoiType> types,
					  @Min(50) @Max(5000) int maxDistanceMeters,
					  @Min(1000) @Max(500_000) int maxGapMeters) {
	}
}
