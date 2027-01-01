package de.wegelust.settings;

import de.wegelust.poi.PoiType;
import de.wegelust.routing.DayLimits;
import de.wegelust.settings.Remembered.AchievementChoice;
import de.wegelust.settings.Remembered.BaseMap;
import de.wegelust.settings.Remembered.Heatmap;
import de.wegelust.settings.Remembered.LoopForm;
import de.wegelust.settings.Remembered.MapChoice;
import de.wegelust.settings.Remembered.Place;
import de.wegelust.settings.Remembered.Stop;
import de.wegelust.settings.Remembered.SupplyChoice;
import de.wegelust.settings.Remembered.TripForm;
import de.wegelust.suggestion.Criteria;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static java.util.stream.Collectors.toSet;

@Repository
public class RememberedRepository {

	private final JdbcClient jdbc;
	private final JsonMapper json;

	RememberedRepository(JdbcClient jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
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
				trip, new SupplyChoice(rs.getBoolean("supply"), types(rs, "supply_types"), stops(rs)), loop(rs), new AchievementChoice(rs.getBoolean("animation"))))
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
		jdbc.sql("update settings set supply = :supply, supply_types = :types, supply_stops = :stops::jsonb where user_id = :userId")
			.param("userId", userId)
			.param("supply", supply.visible())
			.param("types", names(supply.types()))
			.param("stops", json.writeValueAsString(supply.stops()))
			.update();
	}

	public void updateLoop(long userId, LoopForm loop) {
		jdbc.sql("""
				update settings set loop_distance_meters = :distance, loop_mtb_distance_meters = :mtbDistance,
				  loop_distance_tolerance_meters = :distanceTolerance, loop_ascent_meters = :ascent,
				  loop_ascent_tolerance_meters = :ascentTolerance, loop_ways = :ways where user_id = :userId""")
			.param("userId", userId)
			.param("distance", loop.distanceMeters())
			.param("mtbDistance", loop.mtbDistanceMeters())
			.param("distanceTolerance", loop.distanceToleranceMeters())
			.param("ascent", loop.ascentMeters(), Types.INTEGER)
			.param("ascentTolerance", loop.ascentToleranceMeters())
			.param("ways", loop.ways().name())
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

	private List<Stop> stops(ResultSet rs) throws SQLException {
		return List.of(json.readValue(rs.getString("supply_stops"), Stop[].class));
	}

	private static LoopForm loop(ResultSet rs) throws SQLException {
		return new LoopForm(rs.getInt("loop_distance_meters"), rs.getInt("loop_mtb_distance_meters"),
			rs.getInt("loop_distance_tolerance_meters"), rs.getObject("loop_ascent_meters", Integer.class),
			rs.getInt("loop_ascent_tolerance_meters"), Criteria.Ways.valueOf(rs.getString("loop_ways")));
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
