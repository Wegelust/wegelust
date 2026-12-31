package de.wegelust.settings;

import de.wegelust.poi.PoiType;
import de.wegelust.routing.DayLimits;
import de.wegelust.settings.Remembered.AchievementChoice;
import de.wegelust.settings.Remembered.BaseMap;
import de.wegelust.settings.Remembered.Heatmap;
import de.wegelust.settings.Remembered.MapChoice;
import de.wegelust.settings.Remembered.Place;
import de.wegelust.settings.Remembered.SupplyChoice;
import de.wegelust.settings.Remembered.TripForm;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Arrays;
import java.util.Set;

import static java.util.stream.Collectors.toSet;

@Repository
public class RememberedRepository {

	private final JdbcClient jdbc;

	RememberedRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Remembered get(long userId) {
		TripForm trip = jdbc.sql("select * from trip_form where user_id = :userId").param("userId", userId)
			.query((rs, _) -> trip(rs)).single();
		return jdbc.sql("select * from settings where user_id = :userId")
			.param("userId", userId)
			.query((rs, _) -> new Remembered(
				new MapChoice(BaseMap.valueOf(rs.getString("base_map")), rs.getBoolean("cycle_routes"),
					rs.getInt("cycle_routes_opacity"), rs.getBoolean("mtb_trails"), rs.getInt("mtb_trails_opacity"),
					rs.getBoolean("hillshading"), rs.getInt("hillshading_opacity"),
					rs.getBoolean("contours"), rs.getInt("contours_opacity"), rs.getBoolean("terrain"),
					Heatmap.valueOf(rs.getString("heatmap"))),
				trip, new SupplyChoice(rs.getBoolean("supply"), types(rs, "supply_types")), new AchievementChoice(rs.getBoolean("animation"))))
			.single();
	}

	public void updateMap(long userId, MapChoice map) {
		jdbc.sql("""
				update settings set base_map = :baseMap, cycle_routes = :cycleRoutes,
				  cycle_routes_opacity = :cycleRoutesOpacity, mtb_trails = :mtbTrails,
				  mtb_trails_opacity = :mtbTrailsOpacity, hillshading = :hillshading,
				  hillshading_opacity = :hillshadingOpacity, contours = :contours,
				  contours_opacity = :contoursOpacity, terrain = :terrain, heatmap = :heatmap where user_id = :userId""")
			.param("userId", userId)
			.param("baseMap", map.baseMap().name())
			.param("cycleRoutes", map.cycleRoutes())
			.param("cycleRoutesOpacity", map.cycleRoutesOpacity())
			.param("mtbTrails", map.mtbTrails())
			.param("mtbTrailsOpacity", map.mtbTrailsOpacity())
			.param("hillshading", map.hillshading())
			.param("hillshadingOpacity", map.hillshadingOpacity())
			.param("contours", map.contours())
			.param("contoursOpacity", map.contoursOpacity())
			.param("terrain", map.terrain())
			.param("heatmap", map.heatmap().name())
			.update();
	}

	public void updateSupply(long userId, SupplyChoice supply) {
		jdbc.sql("update settings set supply = :supply, supply_types = :types where user_id = :userId")
			.param("userId", userId)
			.param("supply", supply.visible())
			.param("types", names(supply.types()))
			.update();
	}

	public void updateAchievements(long userId, AchievementChoice achievements) {
		jdbc.sql("update settings set animation = :animation where user_id = :userId")
			.param("userId", userId)
			.param("animation", achievements.animation())
			.update();
	}

	public void updateTrip(long userId, TripForm trip) {
		Place start = trip.start();
		Place destination = trip.destination();
		jdbc.sql("""
				update trip_form set start_lon = :startLon, start_lat = :startLat, start_label = :startLabel,
				  destination_lon = :destinationLon, destination_lat = :destinationLat,
				  destination_label = :destinationLabel, days = :days, rest_days = :restDays,
				  max_day_distance_meters = :distance, max_day_ascent_meters = :ascent,
				  lodging_types = :lodgingTypes, lodging_distance_meters = :lodgingDistance, supply = :supply,
				  supply_types = :supplyTypes, supply_distance_meters = :supplyDistance, supply_gap_meters = :supplyGap
				where user_id = :userId""")
			.param("userId", userId)
			.param("startLon", start == null ? null : start.lon(), Types.DOUBLE)
			.param("startLat", start == null ? null : start.lat(), Types.DOUBLE)
			.param("startLabel", start == null ? null : start.label(), Types.VARCHAR)
			.param("destinationLon", destination == null ? null : destination.lon(), Types.DOUBLE)
			.param("destinationLat", destination == null ? null : destination.lat(), Types.DOUBLE)
			.param("destinationLabel", destination == null ? null : destination.label(), Types.VARCHAR)
			.param("days", trip.days())
			.param("restDays", trip.restDays())
			.param("distance", trip.limits().distanceMeters())
			.param("ascent", trip.limits().ascentMeters())
			.param("lodgingTypes", names(trip.lodgingTypes()))
			.param("lodgingDistance", trip.lodgingDistanceMeters())
			.param("supply", trip.supply())
			.param("supplyTypes", names(trip.supplyTypes()))
			.param("supplyDistance", trip.supplyDistanceMeters())
			.param("supplyGap", trip.supplyGapMeters())
			.update();
	}

	private static TripForm trip(ResultSet rs) throws SQLException {
		return new TripForm(place(rs, "start"), place(rs, "destination"), rs.getInt("days"), rs.getInt("rest_days"),
			new DayLimits(rs.getInt("max_day_distance_meters"), rs.getInt("max_day_ascent_meters")),
			types(rs, "lodging_types"), rs.getInt("lodging_distance_meters"), rs.getBoolean("supply"),
			types(rs, "supply_types"), rs.getInt("supply_distance_meters"), rs.getInt("supply_gap_meters"));
	}

	private static @Nullable Place place(ResultSet rs, String prefix) throws SQLException {
		return rs.getObject(prefix + "_lon") == null ? null
			: new Place(rs.getDouble(prefix + "_lon"), rs.getDouble(prefix + "_lat"), rs.getString(prefix + "_label"));
	}

	private static Set<PoiType> types(ResultSet rs, String column) throws SQLException {
		return Arrays.stream((String[]) rs.getArray(column).getArray()).map(PoiType::valueOf).collect(toSet());
	}

	private static String[] names(Set<PoiType> types) {
		return types.stream().map(PoiType::name).sorted().toArray(String[]::new);
	}
}
