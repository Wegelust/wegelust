package de.wegelust.settings;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SettingsRepository {

	private final JdbcClient jdbc;

	SettingsRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Settings get(long userId) {
		return jdbc.sql("""
				select pause_minutes, climb_min_length_meters, climb_min_gradient_percent, road_speed, gravel_speed, mtb_speed
				from settings where user_id = :userId""")
			.param("userId", userId)
			.query(Settings.class)
			.single();
	}

	public void update(long userId, Settings settings) {
		jdbc.sql("""
				update settings set pause_minutes = :pause, climb_min_length_meters = :length,
				  climb_min_gradient_percent = :gradient, road_speed = :roadSpeed, gravel_speed = :gravelSpeed,
				  mtb_speed = :mtbSpeed
				where user_id = :userId""")
			.param("userId", userId)
			.param("pause", settings.pauseMinutes())
			.param("length", settings.climbMinLengthMeters())
			.param("gradient", settings.climbMinGradientPercent())
			.param("roadSpeed", settings.roadSpeed())
			.param("gravelSpeed", settings.gravelSpeed())
			.param("mtbSpeed", settings.mtbSpeed())
			.update();
	}

	public MapSettings getMap(long userId) {
		return jdbc.sql("select scrolling, map_style from settings where user_id = :userId")
			.param("userId", userId)
			.query(MapSettings.class)
			.single();
	}

	public void updateMap(long userId, MapSettings settings) {
		jdbc.sql("update settings set scrolling = :scrolling, map_style = :mapStyle where user_id = :userId")
			.param("userId", userId)
			.param("scrolling", settings.scrolling().name())
			.param("mapStyle", settings.mapStyle().name())
			.update();
	}

	/** Whether rough places along the routes of the user may be sent to the provider of the weather. */
	public boolean isWeatherWanted(long userId) {
		return jdbc.sql("select weather from settings where user_id = :userId").param("userId", userId).query(Boolean.class).single();
	}

	public void updateWeather(long userId, boolean wanted) {
		jdbc.sql("update settings set weather = :weather where user_id = :userId").param("userId", userId).param("weather", wanted).update();
	}
}
