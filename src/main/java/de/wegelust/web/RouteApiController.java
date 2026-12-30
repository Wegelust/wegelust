package de.wegelust.web;

import de.wegelust.analysis.Climb;
import de.wegelust.analysis.Slope;
import de.wegelust.geo.Coordinate;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteFollower;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RouteService;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import de.wegelust.tour.Tour;
import de.wegelust.tour.TourRepository;
import de.wegelust.user.SignedInUser;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Calculates routes while they are planned. */
@RestController
@RequestMapping("/api")
class RouteApiController {

	/** Enough for a trip of three weeks with supplies. */
	static final int MAX_WAYPOINTS = 300;
	private static final int MAX_NAME_LENGTH = 200;

	private final RouteService routes;
	private final RouteFollower follower;
	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final RouteLimit limit;
	private final LineAnalysis analyses;

	RouteApiController(RouteService routes, RouteFollower follower, TourRepository tours,
					   RecordingRepository recordings, RouteLimit limit, LineAnalysis analyses) {
		this.routes = routes;
		this.follower = follower;
		this.tours = tours;
		this.recordings = recordings;
		this.limit = limit;
		this.analyses = analyses;
	}

	@PostMapping("/routes")
	RouteResponse calculate(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody RouteRequest request) {
		Route route = limit.calculate(user, () -> routes.calculate(request.waypoints(), request.mode(), request.profile()));
		LineAnalysis.Result analysis = analyses.of(user, route.coordinates());
		return new RouteResponse(LineJson.toArrays(route.coordinates()), route.distanceMeters(), route.ascentMeters(),
			route.waypointDistances(), route.legAscents(), analysis.steepest(), analysis.slopes(),
			analysis.climbs(), route.surfaces());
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
		return draft(user, name.length() > MAX_NAME_LENGTH ? tour.name() : name, tour.bike(), tour.coordinates(), tour.pois());
	}

	/** A new route along a ride. */
	@PostMapping("/recordings/{id}/draft")
	DraftResponse draftFromRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Recording recording = recordings.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		return draft(user, recording.name(), recording.bike(), recording.coordinates(), List.of());
	}

	private DraftResponse draft(SignedInUser user, String name, Bike bike, List<Coordinate> line, List<RememberedPoi> remembered) {
		BikeProfile profile = BikeProfile.toFollow(bike);
		RouteFollower.Followed followed = limit.calculate(user, () -> follower.follow(line, profile));
		return new DraftResponse(name, followed.mode(), profile, followed.waypoints(), remembered, LineJson.toArrays(line));
	}

	private Tour find(SignedInUser user, long id) {
		return tours.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	record RouteRequest(@NotNull @Size(max = MAX_WAYPOINTS) List<@Valid Waypoint> waypoints, @NotNull RouteMode mode,
						@NotNull BikeProfile profile) {
	}

	record RouteResponse(List<double[]> coordinates, double distanceMeters, double ascentMeters,
						 List<Double> waypointDistances, List<Double> legAscents, @Nullable Climb steepest, List<Slope> slopes,
						 List<Climb> climbs, List<SurfaceSection> surfaces) {
	}

	/** @param original the line that the route follows as far as possible */
	record DraftResponse(String name, RouteMode mode, BikeProfile profile, List<Waypoint> waypoints, List<RememberedPoi> pois,
						 List<double[]> original) {
	}
}
