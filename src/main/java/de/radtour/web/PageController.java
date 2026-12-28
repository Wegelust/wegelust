package de.radtour.web;

import de.radtour.RadtourProperties;
import de.radtour.gpx.Gpx;
import de.radtour.gpx.GpxImportService;
import de.radtour.gpx.GpxImportService.ImportType;
import de.radtour.recording.RecordingRepository;
import de.radtour.tour.Tour;
import de.radtour.tour.TourRepository;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Controller
class PageController {

	private final RadtourProperties properties;
	private final TourRepository tours;
	private final RecordingRepository recordings;
	private final GpxImportService importService;

	PageController(RadtourProperties properties, TourRepository tours, RecordingRepository recordings,
				   GpxImportService importService) {
		this.properties = properties;
		this.tours = tours;
		this.recordings = recordings;
		this.importService = importService;
	}

	@GetMapping("/")
	String planner(Model model) {
		return page("planner", model);
	}

	@GetMapping("/touren/{id}/bearbeiten")
	String planner(@PathVariable long id, Model model) {
		find(id);
		return planner(model);
	}

	@GetMapping("/touren/{id}/gpx")
	ResponseEntity<byte[]> export(@PathVariable long id) {
		Tour tour = find(id);
		String fileName = tour.name().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_") + ".gpx";
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType("application/gpx+xml"))
			.header(HttpHeaders.CONTENT_DISPOSITION,
				ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString())
			.body(Gpx.write(tour.name(), tour.coordinates()));
	}

	@GetMapping("/touren")
	String tours(Model model) {
		model.addAttribute("tours", tours.findAll());
		model.addAttribute("recordings", recordings.findAll());
		return page("tours", model);
	}

	/** The script reads the selected tour from the address. */
	@GetMapping("/touren/{id}")
	String tour(@PathVariable long id, Model model) {
		find(id);
		return tours(model);
	}

	@GetMapping("/aufzeichnungen/{id}")
	String recording(@PathVariable long id, Model model) {
		if (recordings.findCoordinates(id).isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return tours(model);
	}

	@GetMapping("/import")
	String importForm(Model model) {
		return page("import", model);
	}

	/** Planner, tours and import are views of the same page, so that the map stays when switching between them. */
	private String page(String view, Model model) {
		model.addAttribute("map", properties.map());
		model.addAttribute("view", view);
		return "planner";
	}

	@PostMapping("/touren/import")
	String importFiles(@RequestParam List<MultipartFile> files, @RequestParam ImportType type,
					   RedirectAttributes redirect) {
		redirect.addFlashAttribute("importResult",
			importService.importFiles(files.stream().filter(file -> !file.isEmpty()).toList(), type));
		return "redirect:/touren";
	}

	@PostMapping("/touren/{id}/delete")
	String deleteTour(@PathVariable long id) {
		tours.delete(id);
		return "redirect:/touren";
	}

	@PostMapping("/aufzeichnungen/{id}/delete")
	String deleteRecording(@PathVariable long id) {
		recordings.delete(id);
		return "redirect:/touren";
	}

	private Tour find(long id) {
		return tours.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}
}
