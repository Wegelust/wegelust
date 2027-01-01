package de.wegelust.web;

import de.wegelust.poi.PoiService;
import de.wegelust.poi.PoiType;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.DayLimits;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.TripDay;
import de.wegelust.routing.Waypoint;
import de.wegelust.search.SearchQueue;
import de.wegelust.suggestion.AlternativeService;
import de.wegelust.suggestion.Criteria;
import de.wegelust.suggestion.SuggestionService;
import de.wegelust.supply.Supply;
import de.wegelust.supply.WantedStop;
import de.wegelust.trip.TripCriteria;
import de.wegelust.trip.TripService;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Searches for round trips, other ways and trips of several days, which take a while. */
@RestController
@RequestMapping("/api")
class SearchApiController {

	private final SuggestionService suggestions;
	private final AlternativeService alternatives;
	private final TripService trips;
	private final SearchQueue searches;

	SearchApiController(SuggestionService suggestions, AlternativeService alternatives, TripService trips, SearchQueue searches) {
		this.suggestions = suggestions;
		this.alternatives = alternatives;
		this.trips = trips;
		this.searches = searches;
	}

	@PostMapping("/suggestions")
	SuggestionResponse suggestions(@AuthenticationPrincipal SignedInUser user, HttpSession session,
								   @Valid @RequestBody SuggestionRequest request) {
		Criteria criteria = new Criteria(
			request.start().toCoordinate(), request.profile(),
			new Criteria.Target(request.distanceMeters(), request.distanceToleranceMeters()),
			request.ascentMeters() == null ? null
				: new Criteria.Target(request.ascentMeters(), request.ascentToleranceMeters()),
			request.ways(),
			request.stops().stream().map(stop -> new WantedStop(stop.types(), stop.meters())).toList());
		SuggestionService.Result result = searches.run(searcher(user, session), user.isDemo(), suggestions.expectedDuration(criteria),
			search -> suggestions.suggest(user.id(), criteria, search));
		return new SuggestionResponse(result.calculated(), result.suggestions().stream()
			.map(suggestion -> new SuggestionBody(suggestion.waypoints(), LineJson.toArrays(suggestion.coordinates()),
				suggestion.distanceMeters(), suggestion.ascentMeters(), suggestion.distanceFits(),
				suggestion.ascentFits(), suggestion.riddenShare(), suggestion.surfaces(), suggestion.supply()))
			.toList(), result.supplyProblem(), result.covered(), result.missingTrails());
	}

	/** Other ways for a part of a route. */
	@PostMapping("/alternatives")
	AlternativesResponse alternatives(@AuthenticationPrincipal SignedInUser user, HttpSession session,
									  @Valid @RequestBody AlternativesRequest request) {
		AlternativeService.Wish wish = new AlternativeService.Wish(request.waypoints(), request.mode(), request.profile(),
			request.fromMeters(), request.toMeters(), request.ways());
		AlternativeService.Result result = searches.run(searcher(user, session), user.isDemo(), alternatives.expectedDuration(wish),
			search -> alternatives.find(user.id(), wish, search));
		return new AlternativesResponse(result.calculated(), result.alternatives().stream()
			.map(way -> new AlternativeBody(way.waypoints(), LineJson.toArrays(way.coordinates()), way.moreMeters(), way.moreAscent(),
				way.riddenShare(), way.surfaces(), way.days()))
			.toList());
	}

	/** Takes up to about a minute, {@link #searchProgress} tells how far it is. */
	@PostMapping("/trips")
	TripResponse trips(@AuthenticationPrincipal SignedInUser user, HttpSession session, @Valid @RequestBody TripRequest request) {
		checkMayPlanTrips(user);
		TripSupplyRequest supply = request.supply();
		TripCriteria criteria = new TripCriteria(request.start().toCoordinate(),
			request.destination().toCoordinate(), request.profile(), request.days(), request.restDays(), request.limits(),
			new TripCriteria.Lodging(request.lodging().types(), request.lodging().maxDistanceMeters()),
			supply == null ? null
				: new Supply(supply.types(), supply.maxDistanceMeters(), supply.maxGapMeters()));
		TripService.Trips result = searches.run(searcher(user, session), user.isDemo(), trips.expectedDuration(),
			search -> trips.plan(criteria, search));
		TripService.Problem problem = result.problem();
		return new TripResponse(
			result.variants().stream()
				.map(variant -> new VariantBody(variant.goal(), variant.waypoints(), variant.places(),
					LineJson.toArrays(variant.coordinates()), variant.distanceMeters(), variant.ascentMeters(), variant.days(),
					variant.longestGapMeters()))
				.toList(),
			problem == null ? null : new ProblemBody(problem.title(), problem.text(), problem.fittingDays(),
				problem.line() == null ? null : LineJson.toArrays(problem.line())),
			result.supplyProblem(), result.covered());
	}

	/** Trips of several days need an own account. The demo only shows that they exist. */
	static void checkMayPlanTrips(SignedInUser user) {
		if (user.isDemo()) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		}
	}

	/** Many people share the demo account, so there each session counts on its own. */
	private static String searcher(SignedInUser user, HttpSession session) {
		return user.isDemo() ? session.getId() : "user " + user.id();
	}

	/** Of the suggestions or trips that are calculated for this user. Empty if there is nothing. */
	@GetMapping("/searches/progress")
	Map<String, Object> searchProgress(@AuthenticationPrincipal SignedInUser user, HttpSession session) {
		SearchQueue.Status status = searches.status(searcher(user, session));
		return status == null ? Map.of() : Map.of("step", status.progress().step(), "done", status.progress().done(),
			"ahead", status.ahead(), "remainingSeconds", status.remaining().toSeconds(), "elapsedSeconds", status.elapsed().toSeconds());
	}

	@DeleteMapping("/searches")
	Map<String, Object> stopSearch(@AuthenticationPrincipal SignedInUser user, HttpSession session) {
		searches.stop(searcher(user, session));
		return Map.of();
	}

	/**
	 * @param ascentMeters null if any ascent is fine
	 * @param stops        empty if supplies do not matter
	 */
	record SuggestionRequest(@NotNull @Valid Waypoint start, @NotNull BikeProfile profile,
							 @Min(5_000) @Max(300_000) int distanceMeters,
							 @Min(500) @Max(100_000) int distanceToleranceMeters,
							 @Nullable @Min(0) @Max(10_000) Integer ascentMeters,
							 @Min(10) @Max(5_000) int ascentToleranceMeters,
							 @NotNull Criteria.Ways ways, @NotNull @Size(max = 10) List<@Valid StopRequest> stops) {
	}

	/** @param meters roughly where the round trip should lead to one of these places, from the start */
	record StopRequest(@NotNull @Size(min = 1) Set<PoiType> types, @Min(0) @Max(300_000) int meters) {
	}

	/**
	 * @param calculated    number of round trips the suggestions were chosen from
	 * @param supplyProblem why supplies are missing, null if there was no problem
	 * @param covered       whether there is data about supplies everywhere, or they do not matter
	 * @param missingTrails why no round trip was led to trails, null if one was or if they do not matter
	 */
	record SuggestionResponse(int calculated, List<SuggestionBody> suggestions,
							  SuggestionService.@Nullable SupplyProblem supplyProblem, boolean covered,
							  SuggestionService.@Nullable MissingTrails missingTrails) {
	}

	record SuggestionBody(List<Waypoint> waypoints, List<double[]> coordinates, double distanceMeters,
						  double ascentMeters, boolean distanceFits, boolean ascentFits, @Nullable Double riddenShare,
						  List<SurfaceSection> surfaces, SuggestionService.@Nullable SupplyResult supply) {
	}

	/** @param fromMeters where the part begins, from the start of the route */
	record AlternativesRequest(@NotNull @Size(min = 2, max = RouteApiController.MAX_WAYPOINTS) List<@Valid Waypoint> waypoints,
							   @NotNull RouteMode mode, @NotNull BikeProfile profile, @Min(0) int fromMeters, @Max(5_000_000) int toMeters,
							   @NotNull Criteria.Ways ways) {

		static final int MIN_METERS = 1000;

		@AssertTrue
		boolean isLongEnough() {
			return toMeters - fromMeters >= MIN_METERS;
		}
	}

	/** @param calculated number of ways the alternatives were chosen from */
	record AlternativesResponse(int calculated, List<AlternativeBody> alternatives) {
	}

	/**
	 * @param waypoints   of the whole route with this alternative
	 * @param coordinates only of the part that is different
	 * @param days        of the whole trip with this alternative, empty for a route of a single day
	 */
	record AlternativeBody(List<Waypoint> waypoints, List<double[]> coordinates, double moreMeters, double moreAscent,
						   @Nullable Double riddenShare, List<SurfaceSection> surfaces, List<TripDay> days) {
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
}
