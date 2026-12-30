package de.wegelust.web;

import de.wegelust.importing.ImportService;
import de.wegelust.importing.ImportService.ImportType;
import de.wegelust.importing.ImportService.KomootImport;
import de.wegelust.importing.ImportService.KomootTour;
import de.wegelust.picture.PictureException;
import de.wegelust.picture.PictureOwner;
import de.wegelust.picture.PictureService;
import de.wegelust.routing.Bike;
import de.wegelust.storage.StorageFullException;
import de.wegelust.track.UnreadableFileException;
import de.wegelust.user.SignedInUser;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Imports what the user has exported from Komoot with komootgpx, see docs/KOMOOT-IMPORT.md. The browser sends one tour after
 * the other, and then its pictures. Problems with a single file are part of the answer, so that the others can follow.
 */
@RestController
@RequestMapping("/api/import/komoot")
class KomootController {

	private final ImportService importService;
	private final PictureService pictures;

	KomootController(ImportService importService, PictureService pictures) {
		this.importService = importService;
		this.pictures = pictures;
	}

	/** What has already been imported, also if it has been deleted here. */
	@GetMapping
	List<Known> known(@AuthenticationPrincipal SignedInUser user) {
		return importService.findKomootTours(user.id()).stream()
			.map(tour -> new Known(tour.komootId(), tour.id() == null))
			.toList();
	}

	/** @param force also if it has been deleted here or changed at Komoot since the last import */
	@PostMapping
	Result importTour(@AuthenticationPrincipal SignedInUser user, @RequestParam MultipartFile file, @RequestParam ImportType type,
					  @RequestParam Bike bike, @RequestParam(defaultValue = "false") boolean force) throws IOException {
		try {
			KomootImport result = importService.importFromKomoot(user.id(), file.getBytes(), type, bike, force);
			PictureOwner owner = owner(result.type(), result.id());
			return new Result(result.outcome().name(), owner == null ? null : owner.path(),
				owner == null ? Set.of() : pictures.findHashes(user.id(), owner));
		} catch (UnreadableFileException e) {
			return new Result("UNREADABLE", null, Set.of());
		} catch (StorageFullException e) {
			return new Result("FULL", null, Set.of());
		}
	}

	/** For a tour that has been imported before. */
	@PostMapping("/{komootId}/pictures")
	Result importPicture(@AuthenticationPrincipal SignedInUser user, @PathVariable String komootId, @RequestParam MultipartFile file)
		throws IOException {

		PictureOwner owner = importService.findKomootTour(user.id(), komootId).map(KomootController::owner)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		try {
			pictures.add(user.id(), owner, PictureService.Source.KOMOOT, file.getBytes());
			return new Result("NEW", owner.path(), Set.of());
		} catch (PictureException e) {
			return new Result("UNREADABLE", owner.path(), Set.of());
		} catch (StorageFullException e) {
			return new Result("FULL", owner.path(), Set.of());
		}
	}

	private static @Nullable PictureOwner owner(KomootTour tour) {
		return owner(tour.type(), tour.id());
	}

	private static @Nullable PictureOwner owner(ImportType type, @Nullable Long id) {
		return id == null ? null : type == ImportType.PLANNED ? PictureOwner.tour(id) : PictureOwner.recording(id);
	}

	/** @param deleted whether it has been deleted here */
	record Known(String id, boolean deleted) {
	}

	/**
	 * @param outcome  one of {@link ImportService.KomootOutcome}, UNREADABLE, or FULL if there is no space left
	 * @param path     of the page of the tour, null if there is none
	 * @param pictures SHA-256 of the files that do not have to be sent
	 */
	record Result(String outcome, @Nullable String path, Set<String> pictures) {
	}
}
