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
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.tour.TourRepository;
import de.wegelust.tour.TourSummary;
import de.wegelust.user.SignedInUser;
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
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

/** Planned and imported tours. */
@RestController
@RequestMapping("/api")
class TourApiController {

	private final TourRepository tours;
	private final TourOverviewService overview;
	private final RouteService routes;
	private final SurfaceQueue surfaces;
	private final StorageUsage storage;
	private final RouteLimit limit;
	private final LineAnalysis analyses;

	TourApiController(TourRepository tours, TourOverviewService overview, RouteService routes,
					  SurfaceQueue surfaces, StorageUsage storage, RouteLimit limit, LineAnalysis analyses) {
		this.tours = tours;
		this.overview = overview;
		this.routes = routes;
		this.surfaces = surfaces;
		this.storage = storage;
		this.limit = limit;
		this.analyses = analyses;
	}

	@GetMapping("/tours/{id}")
	TourResponse tour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Tour tour = find(user, id);
		LineAnalysis.Result analysis = analyses.of(user, tour.coordinates());
		return new TourResponse(tour.id(), tour.name(), tour.mode(), tour.profile(), tour.waypoints(),
			tour.pois(), tour.waypointPois(), LineJson.toArrays(tour.coordinates()), tour.distanceMeters(), tour.ascentMeters(),
			analysis.steepest(), analysis.slopes(), analysis.climbs(), tour.limits(), tour.speed(),
			tour.surfaces());
	}

	/** The simplified lines of all tours and how often they have been ridden, those on top have the highest order. */
	@GetMapping("/tours/lines")
	Map<String, Object> tourLines(@AuthenticationPrincipal SignedInUser user) {
		List<TourOverviewService.Line> lines = overview.lines(user.id());
		Map<Long, List<Long>> rides = overview.ridesByTour(user.id());
		Map<Long, String> names = tours.findAll(user.id()).stream().collect(toMap(TourSummary::id, TourSummary::name));
		List<Map<String, Object>> features = IntStream.range(0, lines.size())
			.<Map<String, Object>>mapToObj(order -> Map.of(
				"type", "Feature",
				"id", lines.get(order).id(),
				"properties", Map.of("color", lines.get(order).color(), "order", order,
					"name", names.getOrDefault(lines.get(order).id(), ""),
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
	Map<String, Long> create(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody TourRequest request) {
		checkPlaces(request);
		storage.check(user.id());
		Route route = calculate(user, request);
		return Map.of("id", tours.insert(user.id(), request.name().strip(), request.mode(), request.profile(),
			request.waypoints(), request.pois(), request.waypointPois(), request.limits(), request.speed(), route));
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
		Route route = calculate(user, request);
		tours.update(user.id(), id, request.name().strip(), request.mode(), request.profile(), request.waypoints(),
			request.pois(), request.waypointPois(), request.limits(), request.speed(), route);
		return Map.of("id", id);
	}

	/** Otherwise a waypoint would refer to nothing. */
	private static void checkPlaces(TourRequest request) {
		Set<String> places = request.waypointPois().stream().map(RememberedPoi::id).collect(toSet());
		if (!request.waypoints().stream().map(Waypoint::poiId).filter(Objects::nonNull).allMatch(places::contains)) {
			throw new IllegalArgumentException("A waypoint refers to an unknown place");
		}
	}

	private Route calculate(SignedInUser user, TourRequest request) {
		return limit.calculate(user, () -> routes.calculate(request.waypoints(), request.mode(), request.profile()));
	}

	private Tour find(SignedInUser user, long id) {
		return tours.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	/**
	 * @param limits null unless it is a trip of several days
	 * @param speed  average in km/h, null for that of the bike
	 */
	record TourRequest(@NotBlank @Size(max = 200) String name, @NotNull RouteMode mode, @NotNull BikeProfile profile,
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
