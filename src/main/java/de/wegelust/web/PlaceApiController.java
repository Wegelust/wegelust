package de.wegelust.web;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.wegelust.geocoding.Focus;
import de.wegelust.geocoding.FoundPlace;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.habit.FrequentPlaces;
import de.wegelust.user.SignedInUser;
import jakarta.servlet.http.HttpSession;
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

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Finds addresses and places by their name. */
@RestController
@RequestMapping("/api")
class PlaceApiController {

	/** For all visitors of the shared account together, each word that is typed needs a few. */
	static final int MAX_DEMO_PER_MINUTE = 300;

	private final Geocoder places;
	private final FrequentPlaces frequentPlaces;
	private final WorkLimit limit;
	private final Cache<String, AtomicInteger> demoSearches = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(1)).build();

	PlaceApiController(Geocoder places, FrequentPlaces frequentPlaces, WorkLimit limit) {
		this.places = places;
		this.frequentPlaces = frequentPlaces;
		this.limit = limit;
	}

	/** Not with GET, because addresses of requests may end up in a log. */
	@PostMapping("/places")
	List<FoundPlace> search(@AuthenticationPrincipal SignedInUser user, HttpSession session,
							@Valid @RequestBody PlaceRequest request) {
		if (user.isDemo() && demoSearches.get("", _ -> new AtomicInteger()).incrementAndGet() > MAX_DEMO_PER_MINUTE) {
			throw new TooBusyException("Im Testkonto suchen gerade viele. Versuche es in einer Minute noch einmal.");
		}
		return limit.run(user, session.getId(),
			() -> places.search(request.text(), new Focus(request.lon(), request.lat(), request.zoom())));
	}

	/** What can be suggested before anything is typed. Nobody lives in the demo account, everybody uses it. */
	@GetMapping("/places/frequent")
	FrequentPlaces.Suggested frequent(@AuthenticationPrincipal SignedInUser user, HttpSession session) {
		return limit.run(user, session.getId(), () -> frequentPlaces.find(user.id(), !user.isDemo()));
	}

	/** The position and the zoom are those of the map. */
	record PlaceRequest(@NotBlank @Size(max = 200) String text,
						@DecimalMin("-180") @DecimalMax("180") double lon, @DecimalMin("-90") @DecimalMax("90") double lat,
						@DecimalMin("0") @DecimalMax("24") double zoom) {
	}
}
