package de.wegelust.web;

import de.wegelust.settings.MapSettings;
import de.wegelust.settings.Remembered;
import de.wegelust.settings.RememberedRepository;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.user.SignedInUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** What the page stores for its user. */
@RestController
@RequestMapping("/api")
class SettingsApiController {

	private final SettingsRepository settings;
	private final RememberedRepository remembered;

	SettingsApiController(SettingsRepository settings, RememberedRepository remembered) {
		this.settings = settings;
		this.remembered = remembered;
	}

	@PutMapping("/settings")
	Settings updateSettings(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Settings request) {
		settings.update(user.id(), request);
		return request;
	}

	@PutMapping("/settings/map")
	MapSettings updateMapSettings(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody MapSettings request) {
		settings.updateMap(user.id(), request);
		return request;
	}

	@PutMapping("/settings/weather")
	WeatherSettings updateWeatherSettings(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody WeatherSettings request) {
		settings.updateWeather(user.id(), request.enabled());
		return request;
	}

	@PutMapping("/remembered/map")
	Remembered.MapChoice rememberMap(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Remembered.MapChoice request) {
		remembered.updateMap(user.id(), request);
		return request;
	}

	@PutMapping("/remembered/trip")
	Remembered.TripForm rememberTrip(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Remembered.TripForm request) {
		remembered.updateTrip(user.id(), request);
		return request;
	}

	@PutMapping("/remembered/supply")
	Remembered.SupplyChoice rememberSupply(@AuthenticationPrincipal SignedInUser user,
										   @Valid @RequestBody Remembered.SupplyChoice request) {
		remembered.updateSupply(user.id(), request);
		return request;
	}

	@PutMapping("/remembered/loop")
	Remembered.LoopForm rememberLoop(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody Remembered.LoopForm request) {
		remembered.updateLoop(user.id(), request);
		return request;
	}

	@PutMapping("/remembered/achievements")
	Remembered.AchievementChoice rememberAchievements(@AuthenticationPrincipal SignedInUser user,
													  @Valid @RequestBody Remembered.AchievementChoice request) {
		remembered.updateAchievements(user.id(), request);
		return request;
	}

	/** Tells an open page whether its user is still signed in, or somebody else. */
	@GetMapping("/session")
	Map<String, Long> session(@AuthenticationPrincipal SignedInUser user) {
		return Map.of("user", user.id());
	}

	/** Also for the export. */
	record WeatherSettings(@NotNull Boolean enabled) {
	}
}
