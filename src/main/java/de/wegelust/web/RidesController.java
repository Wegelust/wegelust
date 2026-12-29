package de.wegelust.web;

import de.wegelust.gpx.GpxImportService;
import de.wegelust.gpx.GpxImportService.Stored;
import de.wegelust.recording.RecordingSources;
import de.wegelust.recording.RecordingSources.Source;
import de.wegelust.routing.Bike;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Set;
import java.util.TreeSet;

/** For apps that send rides with the token of a user, see docs/RIDE-SYNC.md. */
@RestController
@RequestMapping("/api/rides")
class RidesController {

	/** The same as for a file that is uploaded in the browser. */
	private static final int MAX_BYTES = 25 * 1024 * 1024;
	private static final int MAX_ID_LENGTH = 100;

	private final GpxImportService importService;
	private final RecordingSources sources;

	RidesController(GpxImportService importService, RecordingSources sources) {
		this.importService = importService;
		this.sources = sources;
	}

	/** What does not have to be sent again, including what has been deleted here. */
	@GetMapping
	Known known(@AuthenticationPrincipal SignedInUser user, @RequestParam Source source) {
		return new Known(new TreeSet<>(sources.findIds(user.id(), source)));
	}

	/** The body is a GPX or FIT file. It is read here, because Spring would read it without a limit. */
	@PostMapping
	ResponseEntity<?> add(@AuthenticationPrincipal SignedInUser user, @RequestParam Source source, @RequestParam String id,
						  HttpServletRequest request) throws IOException {
		if (id.isBlank() || id.length() > MAX_ID_LENGTH || id.chars().anyMatch(Character::isISOControl)) {
			throw new IllegalArgumentException("Not a usable id");
		}
		if (sources.findIds(user.id(), source).contains(id)) {
			return ResponseEntity.ok(new Result("KNOWN"));
		}
		byte[] content = request.getContentLengthLong() > MAX_BYTES ? null : request.getInputStream().readNBytes(MAX_BYTES + 1);
		if (content == null || content.length > MAX_BYTES) {
			return ResponseEntity.of(ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "Die Datei ist zu groß.")).build();
		}
		Stored stored = importService.importFromDevice(user.id(), content, null, Bike.ROAD);
		sources.remember(user.id(), source, id, stored.id());
		return ResponseEntity.ok(new Result(stored.outcome().name()));
	}

	record Known(Set<String> ids) {
	}

	/** @param outcome one of {@link GpxImportService.Outcome}, or KNOWN if this ride has already been sent */
	record Result(String outcome) {
	}
}
