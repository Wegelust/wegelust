package de.wegelust.web;

import de.wegelust.picture.PictureException;
import de.wegelust.picture.PictureOwner;
import de.wegelust.picture.PictureService;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.storage.StorageFullException;
import de.wegelust.tour.TourRepository;
import de.wegelust.user.SignedInUser;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Pictures of tours and recordings. */
@Controller
class PictureController {

	private final PictureService pictures;
	private final TourRepository tours;
	private final RecordingRepository recordings;

	PictureController(PictureService pictures, TourRepository tours, RecordingRepository recordings) {
		this.pictures = pictures;
		this.tours = tours;
		this.recordings = recordings;
	}

	@GetMapping("/bilder/{id}")
	ResponseEntity<byte[]> picture(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		return show(user, id, false);
	}

	@GetMapping("/bilder/{id}/klein")
	ResponseEntity<byte[]> thumbnail(@AuthenticationPrincipal SignedInUser user, @PathVariable long id) {
		return show(user, id, true);
	}

	/** Pictures never change, but only the browser of their owner may keep them. */
	private ResponseEntity<byte[]> show(SignedInUser user, long id, boolean thumbnail) {
		return pictures.findContent(user.id(), id, thumbnail)
			.map(content -> ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
				.cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable()).body(content))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@PostMapping("/touren/{id}/bilder")
	String addToTour(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam List<MultipartFile> files,
					 RedirectAttributes redirect) throws IOException {
		tours.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		return add(user, PictureOwner.tour(id), files, redirect);
	}

	@PostMapping("/aufzeichnungen/{id}/bilder")
	String addToRecording(@AuthenticationPrincipal SignedInUser user, @PathVariable long id, @RequestParam List<MultipartFile> files,
						  RedirectAttributes redirect) throws IOException {
		recordings.findById(user.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		return add(user, PictureOwner.recording(id), files, redirect);
	}

	/** One unreadable file does not prevent the others. */
	private String add(SignedInUser user, PictureOwner owner, List<MultipartFile> files, RedirectAttributes redirect) throws IOException {
		ArrayList<String> failed = new ArrayList<>();
		boolean full = false;
		for (MultipartFile file : files) {
			try {
				pictures.add(user.id(), owner, PictureService.Source.UPLOAD, file.getBytes());
			} catch (PictureException e) {
				failed.add(file.getOriginalFilename() == null ? "Bild" : file.getOriginalFilename());
			} catch (StorageFullException e) {
				full = true;
				break;
			}
		}
		redirect.addFlashAttribute("failedPictures", failed);
		redirect.addFlashAttribute("picturesFull", full);
		redirect.addFlashAttribute("picturesChanged", true);
		return "redirect:" + owner.path();
	}

	/** Those that are already gone do not prevent the others. */
	@PostMapping("/bilder/delete")
	String delete(@AuthenticationPrincipal SignedInUser user, @RequestParam("picture") List<Long> ids,
				  RedirectAttributes redirect) {
		List<PictureOwner> owners = ids.stream().map(id -> pictures.delete(user.id(), id)).flatMap(Optional::stream).toList();
		if (owners.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		redirect.addFlashAttribute("picturesChanged", true);
		return "redirect:" + owners.getFirst().path();
	}
}
