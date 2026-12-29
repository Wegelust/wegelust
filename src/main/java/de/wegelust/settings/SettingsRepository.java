package de.wegelust.settings;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SettingsRepository {

	private final JdbcClient jdbc;

	SettingsRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Settings get() {
		return jdbc.sql("""
				select pause_minutes, climb_min_length_meters, climb_min_gradient_percent, road_speed, gravel_speed
				from settings""")
			.query(Settings.class)
			.single();
	}

	public void update(Settings settings) {
		jdbc.sql("""
				update settings set pause_minutes = :pause, climb_min_length_meters = :length,
				  climb_min_gradient_percent = :gradient, road_speed = :roadSpeed, gravel_speed = :gravelSpeed""")
			.param("pause", settings.pauseMinutes())
			.param("length", settings.climbMinLengthMeters())
			.param("gradient", settings.climbMinGradientPercent())
			.param("roadSpeed", settings.roadSpeed())
			.param("gravelSpeed", settings.gravelSpeed())
			.update();
	}
}
