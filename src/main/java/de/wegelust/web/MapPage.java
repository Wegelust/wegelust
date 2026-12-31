package de.wegelust.web;

import de.wegelust.WegelustProperties;
import de.wegelust.garmin.GarminService;
import de.wegelust.geocoding.Geocoder;
import de.wegelust.map.SatelliteImages;
import de.wegelust.settings.MapSettings;
import de.wegelust.settings.RememberedRepository;
import de.wegelust.settings.Settings;
import de.wegelust.settings.SettingsRepository;
import de.wegelust.share.ShareRepository;
import de.wegelust.user.SignedInUser;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/** Planner, tours, import, settings and their pages are views of the same page, so that the map stays when switching between them. */
@Component
class MapPage {

	private final WegelustProperties properties;
	private final SettingsRepository settings;
	private final RememberedRepository remembered;
	private final JsonMapper mapper;
	private final ImportMap importMap;
	private final Version version;
	private final SatelliteImages satellite;
	private final GarminService garmin;
	private final ServiceNotices serviceNotices;
	private final Geocoder places;
	private final ShareRepository shares;

	MapPage(WegelustProperties properties, SettingsRepository settings, RememberedRepository remembered, JsonMapper mapper,
			ImportMap importMap, Version version, SatelliteImages satellite, GarminService garmin,
			ServiceNotices serviceNotices, Geocoder places, ShareRepository shares) {
		this.properties = properties;
		this.settings = settings;
		this.remembered = remembered;
		this.mapper = mapper;
		this.importMap = importMap;
		this.version = version.orHead();
		this.satellite = satellite;
		this.garmin = garmin;
		this.serviceNotices = serviceNotices;
		this.places = places;
		this.shares = shares;
	}

	/** Returns the name of the template. */
	String show(String view, SignedInUser user, Model model) {
		model.addAttribute("user", user);
		model.addAttribute("map", properties.map());
		model.addAttribute("satelliteUrl", satellite.url().orElse(null));
		model.addAttribute("warning", user.isAdmin() ? satellite.warning().orElse(null) : null);
		model.addAttribute("searchOutdated", user.isAdmin() && places.isOutdated());
		model.addAttribute("garminAvailable", garmin.isAvailable());
		Map<String, ServiceNotices.Notice> notices = serviceNotices.find(user.id());
		model.addAttribute("serviceNotices", notices);
		model.addAttribute("servicesNotice", ServiceNotices.summarize(notices).orElse(null));
		model.addAttribute("view", view);
		model.addAttribute("hasShares", shares.existsAny(user.id()));
		model.addAttribute("settings", settings.get(user.id()));
		model.addAttribute("defaults", Settings.DEFAULTS);
		model.addAttribute("mapSettings", settings.getMap(user.id()));
		model.addAttribute("mapDefaults", MapSettings.DEFAULTS);
		model.addAttribute("remembered", mapper.writeValueAsString(remembered.get(user.id())));
		model.addAttribute("version", version);
		model.addAttribute("importMap", importMap.imports());
		return "planner";
	}
}
