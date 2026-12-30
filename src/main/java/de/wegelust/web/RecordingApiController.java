package de.wegelust.web;

import de.wegelust.achievement.AchievementService;
import de.wegelust.achievement.Achievements;
import de.wegelust.heatmap.HeatmapService;
import de.wegelust.recording.Recording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.surface.SurfaceQueue;
import de.wegelust.surface.Surfaces;
import de.wegelust.tour.TourOverviewService;
import de.wegelust.user.SignedInUser;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** Rides, and the ways they have in common. */
@RestController
@RequestMapping("/api")
class RecordingApiController {

	private final RecordingRepository recordings;
	private final OwnLines own;
	private final TourOverviewService overview;
	private final HeatmapService heatmap;
	private final SurfaceQueue surfaces;
	private final AchievementService achievements;

	RecordingApiController(RecordingRepository recordings, OwnLines own, TourOverviewService overview,
						   HeatmapService heatmap, SurfaceQueue surfaces, AchievementService achievements) {
		this.recordings = recordings;
		this.own = own;
		this.overview = overview;
		this.heatmap = heatmap;
		this.surfaces = surfaces;
		this.achievements = achievements;
	}

	/** The simplified lines of all rides, only one for those along the same way. The newest ride comes first. */
	@GetMapping("/recordings/lines")
	@Nullable Map<String, Object> recordingLines(@AuthenticationPrincipal SignedInUser user, WebRequest request) {
		List<RecordingSummary> summaries = recordings.findAll(user.id());
		if (LineJson.isKnown(request, overview.revision(user.id()), summaries)) {
			return null;
		}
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
						"distance", rides.isEmpty() ? 0 : rides.getFirst().distanceMeters(),
						"rides", rides.stream().map(RecordingSummary::id).toList()),
					"geometry", LineJson.lineString(line.coordinates()));
			})
			.toList();
		return LineJson.featureCollection(features);
	}

	@GetMapping("/recordings/{id}")
	RecordingResponse recording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		Recording recording = own.recording(user, id);
		return new RecordingResponse(LineJson.toArrays(recording.coordinates()), recording.surfaces());
	}

	@GetMapping("/recordings/{id}/surfaces")
	Surfaces surfacesOfRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		return surfaces.ofRecording(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@GetMapping("/achievements")
	Achievements achievements(@AuthenticationPrincipal SignedInUser user) {
		return achievements.find(user.id());
	}

	@GetMapping("/heatmap")
	Map<String, Object> heatmap(@AuthenticationPrincipal SignedInUser user, @RequestParam(required = false) @Nullable Bike bike) {
		List<Map<String, Object>> features = heatmap.sections(user.id(), bike).stream()
			.map(section -> Map.of(
				"type", "Feature",
				"properties", Map.of("level", section.level()),
				"geometry", LineJson.lineString(section.coordinates())))
			.toList();
		return LineJson.featureCollection(features);
	}

	record RecordingResponse(List<double[]> coordinates, @Nullable List<SurfaceSection> surfaces) {
	}
}
