package de.wegelust.web;

import de.wegelust.analysis.Climb;
import de.wegelust.analysis.Slope;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import de.wegelust.storage.StorageUsage;
import de.wegelust.surface.SurfaceQueue;
import de.wegelust.surface.Surfaces;
import de.wegelust.tour.PlannedTour;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.usage.Usage;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.CompletableFuture;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

/** Planned and imported tours. */
@RestController
@RequestMapping("/api")
class TourApiController {

	private final TourRepository tours;
	private final OwnLines own;
	private final TourOverviewService overview;
	private final RouteService routes;
	private final SurfaceQueue surfaces;
	private final StorageUsage storage;
	private final RouteLimit limit;
	private final Usage usage;
	private final LineAnalysis analyses;

	TourApiController(TourRepository tours, OwnLines own, TourOverviewService overview, RouteService routes,
					  SurfaceQueue surfaces, StorageUsage storage, RouteLimit limit, LineAnalysis analyses, Usage usage) {
		this.tours = tours;
		this.own = own;
		this.overview = overview;
		this.routes = routes;
		this.surfaces = surfaces;
		this.storage = storage;
		this.limit = limit;
		this.analyses = analyses;
		this.usage = usage;
	}

	@GetMapping("/tours/{id}")
	TourResponse tour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Tour tour = own.tour(user, id);
		LineAnalysis.Result analysis = analyses.of(user, tour.coordinates());
		return new TourResponse(tour.id(), tour.name(), tour.mode(), tour.profile(), tour.waypoints(),
			tour.pois(), tour.waypointPois(), LineJson.toArrays(tour.coordinates()), tour.distanceMeters(), tour.ascentMeters(),
			analysis.steepest(), analysis.slopes(), analysis.climbs(), tour.limits(), tour.speed(),
			tour.surfaces());
	}

	/** The simplified lines of all tours and how often they have been ridden, those on top have the highest order. */
	@GetMapping("/tours/lines")
	@Nullable Map<String, Object> tourLines(@AuthenticationPrincipal SignedInUser user, WebRequest request) {
		List<TourSummary> summaries = tours.findAll(user.id());
		if (LineJson.isKnown(request, overview.revision(user.id()), summaries)) {
			return null;
		}
		Map<Long, List<Long>> rides = overview.ridesByTour(user.id());
		Map<Long, TourSummary> byId = summaries.stream().collect(toMap(TourSummary::id, Function.identity()));
		// one may have been added in the meantime
		List<TourOverviewService.Line> lines = overview.lines(user.id()).stream().filter(line -> byId.containsKey(line.id())).toList();
		List<Map<String, Object>> features = IntStream.range(0, lines.size())
			.<Map<String, Object>>mapToObj(order -> Map.of(
				"type", "Feature",
				"id", lines.get(order).id(),
				"properties", Map.of("color", lines.get(order).color(), "order", order,
					"name", byId.get(lines.get(order).id()).name(), "distance", byId.get(lines.get(order).id()).distanceMeters(),
					"rides", rides.getOrDefault(lines.get(order).id(), List.of()).size()),
				"geometry", LineJson.lineString(lines.get(order).coordinates())))
			.toList();
		return LineJson.featureCollection(features);
	}

	/** Asked again and again as long as those of an imported tour still have to be found. */
	@GetMapping("/tours/{id}/surfaces")
	Surfaces surfacesOfTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		return surfaces.ofTour(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@PostMapping("/tours")
	Map<String, Long> create(@AuthenticationPrincipal SignedInUser user, HttpSession session, @Valid @RequestBody TourRequest request) {
		checkPlaces(request);
		storage.check(user.id());
		long id = tours.insert(user.id(), plan(user, session, request));
		usage.tourSaved(user.isDemo());
		return Map.of("id", id);
	}

	/** A prepared tour of the demo account stays as it is, the result is another one. */
	@PutMapping("/tours/{id}")
	Map<String, Long> update(@AuthenticationPrincipal SignedInUser user, HttpSession session, @PathVariable long id,
							 @Valid @RequestBody TourRequest request) {
		Tour tour = own.tour(user, id);
		if (tour.mode() == RouteMode.IMPORTED) {
			throw new IllegalArgumentException("An imported route can not be changed");
		}
		checkPlaces(request);
		if (tours.isPrepared(user.id(), id)) {
			return create(user, session, request);
		}
		storage.check(user.id());
		tours.update(user.id(), id, plan(user, session, request));
		return Map.of("id", id);
	}

	/** Otherwise a waypoint would refer to nothing. */
	private static void checkPlaces(TourRequest request) {
		Set<String> places = request.waypointPois().stream().map(RememberedPoi::id).collect(toSet());
		if (!request.waypoints().stream().map(Waypoint::poiId).filter(Objects::nonNull).allMatch(places::contains)) {
			throw new IllegalArgumentException("A waypoint refers to an unknown place");
		}
	}

	private PlannedTour plan(SignedInUser user, HttpSession session, TourRequest request) {
		if (request.mode() == RouteMode.MULTI_DAY) {
			SearchApiController.checkMayPlanTrips(user);
		}
		Route route = limit.calculate(user, session.getId(), () -> user.isDemo()
			? routes.calculateForDemo(request.waypoints(), request.mode(), request.profile(), new CompletableFuture<>())
			: routes.calculate(request.waypoints(), request.mode(), request.profile()));
		return new PlannedTour(request.name().strip(), request.mode(), request.profile(), request.waypoints(), request.pois(),
			request.waypointPois(), request.limits(), request.speed(), route);
	}

	/**
	 * @param limits null unless it is a trip of several days
	 * @param speed  average in km/h, null for that of the bike
	 */
	record TourRequest(@NotBlank @Size(max = Tour.MAX_NAME_LENGTH) String name, @NotNull RouteMode mode, @NotNull BikeProfile profile,
					   @NotNull @Size(max = RouteApiController.MAX_WAYPOINTS) List<@Valid Waypoint> waypoints,
					   @NotNull @Size(max = 200) List<@Valid RememberedPoi> pois,
					   @NotNull @Size(max = RouteApiController.MAX_WAYPOINTS) List<@Valid RememberedPoi> waypointPois,
					   @Nullable @Valid DayLimits limits,
					   @Nullable @DecimalMin("5") @DecimalMax("60") Double speed) {
	}

	record TourResponse(long id, String name, RouteMode mode, @Nullable BikeProfile profile, List<Waypoint> waypoints,
						List<RememberedPoi> pois, List<RememberedPoi> waypointPois, List<double[]> coordinates,
						double distanceMeters, double ascentMeters, @Nullable Climb steepest, List<Slope> slopes, List<Climb> climbs,
						@Nullable DayLimits limits, @Nullable Double speed, @Nullable List<SurfaceSection> surfaces) {
	}
}
