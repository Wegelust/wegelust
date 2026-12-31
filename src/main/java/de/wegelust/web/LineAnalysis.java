package de.wegelust.web;

import de.wegelust.analysis.Climb;
import de.wegelust.analysis.ElevationProfile;
import de.wegelust.analysis.Slope;
import de.wegelust.geo.Coordinate;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.user.SignedInUser;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;

/** What the browser shows about the elevation of a line. The user decides what counts as a climb. */
@Component
class LineAnalysis {

	private final SettingsRepository settings;

	LineAnalysis(SettingsRepository settings) {
		this.settings = settings;
	}

	Result of(SignedInUser user, List<Coordinate> line) {
		return of(user.id(), line);
	}

	Result of(long userId, List<Coordinate> line) {
		ElevationProfile profile = ElevationProfile.of(line);
		Settings rules = settings.get(userId);
		return new Result(profile.steepest().orElse(null), profile.slopes(),
			profile.climbs(rules.climbMinLengthMeters(), rules.climbMinGradientPercent() / 100));
	}

	record Result(@Nullable Climb steepest, List<Slope> slopes, List<Climb> climbs) {
	}
}
