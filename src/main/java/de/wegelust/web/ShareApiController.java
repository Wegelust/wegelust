package de.wegelust.web;

import de.wegelust.geo.Coordinate;
import de.wegelust.share.Share.Target;
import de.wegelust.share.ShareRepository;
import de.wegelust.share.SharedTour;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.user.SignedInUser;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The lines of everything the user shares, with the colors they have in the other lists. */
@RestController
@RequestMapping("/api")
class ShareApiController {

	private final ShareRepository shares;
	private final TourOverviewService overview;
	private final OwnLines own;

	ShareApiController(ShareRepository shares, TourOverviewService overview, OwnLines own) {
		this.shares = shares;
		this.overview = overview;
		this.own = own;
	}

	@GetMapping("/shares/lines")
	@Nullable Map<String, Object> lines(@AuthenticationPrincipal SignedInUser user, WebRequest request) {
		List<SharedTour> shared = shares.findAll(user.id());
		if (LineJson.isKnown(request, overview.revision(user.id()), shared)) {
			return null;
		}
		List<Map<String, Object>> features = new ArrayList<>();
		if (shared.stream().anyMatch(share -> share.target().isTour())) {
			overview.lines(user.id()).forEach(line ->
				add(features, find(shared, List.of(Target.tour(line.id()))), line.color(), line.coordinates()));
		}
		if (shared.stream().anyMatch(share -> !share.target().isTour())) {
			// rides along the same way have a common line
			overview.rideLines(user.id()).forEach(ride ->
				add(features, find(shared, ride.rides().stream().map(Target::recording).toList()), ride.line().color(), ride.line().coordinates()));
		}
		return LineJson.featureCollection(features);
	}

	private static List<SharedTour> find(List<SharedTour> shared, List<Target> targets) {
		return shared.stream().filter(share -> targets.contains(share.target())).toList();
	}

	/** Whether changes of this tour are visible for others as soon as they are saved. */
	@GetMapping("/shares/tours/{id}")
	Map<String, Boolean> tour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		own.tour(user, id);
		return Map.of("shared", shares.find(user.id(), Target.tour(id)).isPresent());
	}

	/** Tours and rides may have the same id, so the lines have their own. */
	private static void add(List<Map<String, Object>> features, List<SharedTour> shared, int color, List<Coordinate> coordinates) {
		if (shared.isEmpty()) {
			return;
		}
		int order = features.size();
		features.add(Map.of(
			"type", "Feature",
			"id", order + 1,
			"properties", Map.of("color", color, "order", order, "name", shared.getFirst().name(),
				"distance", shared.getFirst().distanceMeters(), "paths", shared.stream().map(share -> share.target().path()).toList()),
			"geometry", LineJson.lineString(coordinates)));
	}
}
