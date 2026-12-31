package de.wegelust.web;

import de.wegelust.geocoding.Focus;
import de.wegelust.geocoding.FoundPlace;
import de.wegelust.geocoding.Geocoder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Finds addresses and places by their name. */
@RestController
@RequestMapping("/api")
class PlaceApiController {

	private final Geocoder places;

	PlaceApiController(Geocoder places) {
		this.places = places;
	}

	/** Not with GET, because addresses of requests may end up in a log. */
	@PostMapping("/places")
	List<FoundPlace> search(@Valid @RequestBody PlaceRequest request) {
		return places.search(request.text(), new Focus(request.lon(), request.lat(), request.zoom()));
	}

	/** The position and the zoom are those of the map. */
	record PlaceRequest(@NotBlank @Size(max = 200) String text,
						@DecimalMin("-180") @DecimalMax("180") double lon, @DecimalMin("-90") @DecimalMax("90") double lat,
						@DecimalMin("0") @DecimalMax("24") double zoom) {
	}
}
