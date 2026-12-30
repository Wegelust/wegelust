package de.wegelust.web;

import de.wegelust.analysis.Climb;
import de.wegelust.analysis.Slope;
import de.wegelust.geo.Coordinate;
import de.wegelust.importing.ImportService;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.routing.Bike;
import de.wegelust.user.SignedInUser;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/** Shows what is in a file before it is imported. */
@RestController
@RequestMapping("/api")
class ImportApiController {

	private final ImportService importService;
	private final LineAnalysis analyses;

	ImportApiController(ImportService importService, LineAnalysis analyses) {
		this.importService = importService;
		this.analyses = analyses;
	}

	/** Shows a file like a planned route before it is imported. Nothing is stored. */
	@PostMapping("/import/preview")
	ImportPreviewResponse previewImport(@AuthenticationPrincipal SignedInUser user, @RequestParam MultipartFile file)
		throws IOException {

		ImportService.Preview preview = importService.preview(Uploads.fileName(file), file.getBytes());
		List<Coordinate> line = preview.coordinates();
		LineAnalysis.Result analysis = analyses.of(user, line);
		return new ImportPreviewResponse(preview.trackCount(), preview.name(), preview.type(), preview.bike(), preview.pois(),
			LineJson.toArrays(line), preview.distanceMeters(), preview.ascentMeters(), analysis.steepest(), analysis.slopes(), analysis.climbs());
	}

	record ImportPreviewResponse(int trackCount, String name, ImportService.ImportType type, @Nullable Bike bike,
								 List<RememberedPoi> pois, List<double[]> coordinates, double distanceMeters,
								 double ascentMeters, @Nullable Climb steepest, List<Slope> slopes, List<Climb> climbs) {
	}
}
