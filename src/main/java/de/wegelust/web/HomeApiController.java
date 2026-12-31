package de.wegelust.web;

import de.wegelust.geo.Coordinate;
import de.wegelust.habit.FrequentPlaces;
import de.wegelust.habit.Home;
import de.wegelust.user.SignedInUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Where the user lives. Each change answers with what is known afterwards. */
@RestController
@RequestMapping("/api/home")
class HomeApiController {

	private final FrequentPlaces places;

	HomeApiController(FrequentPlaces places) {
		this.places = places;
	}

	@GetMapping
	Home home(@AuthenticationPrincipal SignedInUser user) {
		return places.findHome(own(user));
	}

	@PutMapping
	Home enter(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody HomeRequest request) {
		places.enterHome(own(user), new Coordinate(request.lon(), request.lat()), request.address());
		return places.findHome(user.id());
	}

	/** Back to what the rides tell. */
	@DeleteMapping
	Home forget(@AuthenticationPrincipal SignedInUser user) {
		places.forgetHome(own(user));
		return places.findHome(user.id());
	}

	/** Most rides start there now, but the user has not moved. */
	@PutMapping("/rejected")
	Home reject(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Position request) {
		places.rejectHome(own(user), new Coordinate(request.lon(), request.lat()));
		return places.findHome(user.id());
	}

	/** Everybody who uses the demo account would see where somebody lives. */
	private static long own(SignedInUser user) {
		if (user.isDemo()) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		}
		return user.id();
	}

	record HomeRequest(@DecimalMin("-180") @DecimalMax("180") double lon, @DecimalMin("-90") @DecimalMax("90") double lat,
					   @NotBlank @Size(max = 200) String address) {
	}

	record Position(@DecimalMin("-180") @DecimalMax("180") double lon, @DecimalMin("-90") @DecimalMax("90") double lat) {
	}
}
