package de.wegelust.web;

import de.wegelust.analysis.Climb;
import de.wegelust.analysis.Slope;
import de.wegelust.geo.Coordinate;
import de.wegelust.heatmap.HeatmapService;
import de.wegelust.heatmap.RiddenWays;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.Recording;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteFollower;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import de.wegelust.tour.Tour;
import de.wegelust.usage.Usage;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Calculates routes while they are planned. */
@RestController
@RequestMapping("/api")
class RouteApiController {

	/** Enough for a trip of three weeks with supplies. */
	static final int MAX_WAYPOINTS = 300;
	private static final int MAX_ID_LENGTH = 64;

	private final RouteService routes;
	private final RouteFollower follower;
	private final OwnLines own;
	private final RouteLimit limit;
	private final LineAnalysis analyses;
	private final HeatmapService heatmap;
	private final Usage usage;

	RouteApiController(RouteService routes, RouteFollower follower, OwnLines own, RouteLimit limit,
					   LineAnalysis analyses, HeatmapService heatmap, Usage usage) {
		this.routes = routes;
		this.follower = follower;
		this.own = own;
		this.limit = limit;
		this.analyses = analyses;
		this.heatmap = heatmap;
		this.usage = usage;
	}

	@PostMapping("/routes")
	RouteResponse calculate(@AuthenticationPrincipal SignedInUser user, HttpSession session, @Valid @RequestBody RouteRequest request) {
		Route route = limit.calculate(user, session.getId(), request.id(), stopped -> user.isDemo()
			? routes.calculateForDemo(request.waypoints(), request.mode(), request.profile(), stopped)
			: routes.calculate(request.waypoints(), request.mode(), request.profile(), stopped));
		usage.routeCalculated(user.isDemo());
		LineAnalysis.Result analysis = analyses.of(user, route.coordinates());
		RiddenWays ridden = heatmap.riddenWays(user.id());
		return new RouteResponse(LineJson.toArrays(route.coordinates()), route.distanceMeters(), route.ascentMeters(),
			route.waypointDistances(), route.legAscents(), analysis.steepest(), analysis.slopes(),
			analysis.climbs(), route.surfaces(), ridden.isEmpty() ? null : ridden.share(route.coordinates()));
	}

	/** Ends a calculation that nobody waits for any longer. */
	@DeleteMapping("/routes/{calculation}")
	Map<String, Object> stop(@AuthenticationPrincipal SignedInUser user, HttpSession session,
							 @PathVariable @Size(max = MAX_ID_LENGTH) String calculation) {
		limit.stop(user, session.getId(), calculation);
		return Map.of();
	}

	/** A new route along an imported one, which itself can not be changed. Nothing is stored. */
	@PostMapping("/tours/{id}/draft")
	DraftResponse draftFromTour(@AuthenticationPrincipal SignedInUser user, HttpSession session, @PathVariable long id) {
		Tour tour = own.tour(user, id);
		if (tour.mode() != RouteMode.IMPORTED) {
			throw new IllegalArgumentException("Only an imported route has no waypoints");
		}
		// both are in the same list
		String name = tour.name() + " (neu)";
		return draft(user, session, name.length() > Tour.MAX_NAME_LENGTH ? tour.name() : name, tour.bike(), tour.coordinates(), tour.pois());
	}

	/** A new route along a ride. */
	@PostMapping("/recordings/{id}/draft")
	DraftResponse draftFromRecording(@AuthenticationPrincipal SignedInUser user, HttpSession session, @PathVariable long id) {
		Recording recording = own.recording(user, id);
		return draft(user, session, recording.name(), recording.bike(), recording.coordinates(), List.of());
	}

	private DraftResponse draft(SignedInUser user, HttpSession session, String name, Bike bike, List<Coordinate> line,
								List<RememberedPoi> remembered) {
		BikeProfile profile = BikeProfile.toFollow(bike);
		RouteFollower.Followed followed = limit.calculate(user, session.getId(), () -> follower.follow(line, profile, user.isDemo()));
		return new DraftResponse(name, followed.mode(), profile, followed.waypoints(), remembered, LineJson.toArrays(line));
	}

	/** @param id chosen by the browser to stop the calculation, null if it never does that */
	record RouteRequest(@Nullable @Size(max = MAX_ID_LENGTH) String id, @NotNull @Size(max = MAX_WAYPOINTS) List<@Valid Waypoint> waypoints,
						@NotNull RouteMode mode, @NotNull BikeProfile profile) {
	}

	/** @param riddenShare part that has been ridden before, null without any recording */
	record RouteResponse(List<double[]> coordinates, double distanceMeters, double ascentMeters,
						 List<Double> waypointDistances, List<Double> legAscents, @Nullable Climb steepest, List<Slope> slopes,
						 List<Climb> climbs, List<SurfaceSection> surfaces, @Nullable Double riddenShare) {
	}

	/** @param original the line that the route follows as far as possible */
	record DraftResponse(String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints, List<RememberedPoi> pois,
						 List<double[]> original) {
	}
}
