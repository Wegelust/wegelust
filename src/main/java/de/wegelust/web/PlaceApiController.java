package de.wegelust.web;

import de.wegelust.geocoding.Focus;
import de.wegelust.geocoding.FoundPlace;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.habit.FrequentPlaces;
import de.wegelust.user.SignedInUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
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
	private final FrequentPlaces frequentPlaces;

	PlaceApiController(Geocoder places, FrequentPlaces frequentPlaces) {
		this.places = places;
		this.frequentPlaces = frequentPlaces;
	}

	/** Not with GET, because addresses of requests may end up in a log. */
	@PostMapping("/places")
	List<FoundPlace> search(@Valid @RequestBody PlaceRequest request) {
		return places.search(request.text(), new Focus(request.lon(), request.lat(), request.zoom()));
	}

	/** What can be suggested before anything is typed. Nobody lives in the demo account, everybody uses it. */
	@GetMapping("/places/frequent")
	FrequentPlaces.Suggested frequent(@AuthenticationPrincipal SignedInUser user) {
		return frequentPlaces.find(user.id(), !user.isDemo());
	}

	/** The position and the zoom are those of the map. */
	record PlaceRequest(@NotBlank @Size(max = 200) String text,
						@DecimalMin("-180") @DecimalMax("180") double lon, @DecimalMin("-90") @DecimalMax("90") double lat,
						@DecimalMin("0") @DecimalMax("24") double zoom) {
	}
}
