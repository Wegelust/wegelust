package de.wegelust.web;

import de.wegelust.geo.Coordinate;
import de.wegelust.gpx.StorageUsage;
import de.wegelust.highlight.Highlight;
import de.wegelust.highlight.HighlightRepository;
import de.wegelust.highlight.HighlightService;
import de.wegelust.highlight.HighlightService.Decision;
import de.wegelust.highlight.OwnHighlight;
import de.wegelust.highlight.OwnHighlight.Problem;
import de.wegelust.picture.PictureOwner;
import de.wegelust.picture.PictureService;
import de.wegelust.poi.PoiProvider.Place;
import de.wegelust.poi.PoiType;
import de.wegelust.user.SignedInUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** The highlights of the user. Their page is filled by the script, because the map shows them as well. */
@RestController
@RequestMapping("/api/highlights")
class HighlightController {

	private final HighlightService service;
	private final HighlightRepository highlights;
	private final StorageUsage storage;
	private final PictureService pictures;

	HighlightController(HighlightService service, HighlightRepository highlights, StorageUsage storage, PictureService pictures) {
		this.service = service;
		this.highlights = highlights;
		this.storage = storage;
		this.pictures = pictures;
	}

	@GetMapping
	List<Body> findAll(@AuthenticationPrincipal SignedInUser user) {
		return service.findAll(user.id()).stream().map(highlight -> new Body(Highlight.idOf(highlight.id()), highlight.id(), "HIGHLIGHT",
			highlight.name(), highlight.description(), highlight.poiType(), highlight.lon(), highlight.lat(), highlight.archived(),
			highlight.poi() == null ? null : highlight.poi().id(), highlight.problem(), service.newName(highlight),
			service.replacements(highlight).stream().map(Replacement::of).toList(), highlight.tours(),
			highlight.pictures())).toList();
	}

	@PostMapping
	Map<String, String> create(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody NewHighlight request) {
		storage.check(user.id());
		return Map.of("id", Highlight.idOf(service.create(user.id(), request.name().strip(), stripped(request.description()),
			request.lon(), request.lat(), request.poiType(), request.poiId())));
	}

	@PutMapping("/{id}")
	Map<String, String> edit(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @Valid @RequestBody Texts request) {
		found(highlights.edit(user.id(), id, request.name().strip(), stripped(request.description())));
		return Map.of("id", Highlight.idOf(id));
	}

	/** Also moves a highlight, or archives it, if there is nothing to check. */
	@PostMapping("/{id}/decision")
	Map<String, String> decide(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam Decision decision,
							   @RequestParam(required = false) @Nullable Double lon, @RequestParam(required = false) @Nullable Double lat,
							   @RequestParam(required = false) @Nullable String poiId) {
		OwnHighlight highlight = find(user, id);
		if (lon != null && lat != null && !(Math.abs(lon) <= 180 && Math.abs(lat) <= 90)) {
			throw new IllegalArgumentException("This is no position");
		}
		service.decide(highlight, user.id(), decision, lon == null || lat == null ? null : new Coordinate(lon, lat), poiId);
		return Map.of("id", Highlight.idOf(id));
	}

	@DeleteMapping("/{id}")
	Map<String, String> delete(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		found(highlights.delete(user.id(), id));
		return Map.of();
	}

	@PostMapping("/{id}/pictures")
	Map<String, String> addPicture(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam MultipartFile file)
		throws IOException {
		find(user, id);
		pictures.add(user.id(), PictureOwner.highlight(id), PictureService.Source.UPLOAD, file.getBytes());
		return Map.of("id", Highlight.idOf(id));
	}

	@DeleteMapping("/{id}/pictures/{picture}")
	Map<String, String> deletePicture(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @PathVariable long picture) {
		found(find(user, id).pictures().contains(picture));
		pictures.delete(user.id(), picture);
		return Map.of("id", Highlight.idOf(id));
	}

	private OwnHighlight find(SignedInUser user, long id) {
		return service.find(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private static void found(boolean found) {
		if (!found) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
	}

	private static @Nullable String stripped(@Nullable String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}

	/** @param poiId the place it is, null if it is only a point */
	record NewHighlight(@NotBlank @Size(max = 200) String name, @Nullable @Size(max = 2000) String description,
						@DecimalMin("-180") @DecimalMax("180") double lon, @DecimalMin("-90") @DecimalMax("90") double lat,
						@Nullable PoiType poiType, @Nullable @Size(max = 100) String poiId) {
	}

	record Texts(@NotBlank @Size(max = 200) String name, @Nullable @Size(max = 2000) String description) {
	}

	/**
	 * Like {@link HighlightBody}, with what is needed to keep it up to date.
	 *
	 * @param key          the id as a number, for the addresses of this controller
	 * @param problem      what has to be checked, null if there is nothing
	 * @param newName      of the place at OpenStreetMap, null if it did not change
	 * @param replacements where the place may be now
	 * @param tours        how many planned tours contain it
	 * @param pictures     their ids
	 */
	record Body(String id, long key, String type, String name, @Nullable String description, @Nullable PoiType poiType,
				double lon, double lat, boolean archived, @Nullable String poiId, @Nullable Problem problem, @Nullable String newName,
				List<Replacement> replacements, int tours, List<Long> pictures) {
	}

	record Replacement(String poiId, @Nullable String name, double lon, double lat) {

		static Replacement of(Place place) {
			return new Replacement(place.id(), place.name(), place.position().lon(), place.position().lat());
		}
	}
}
