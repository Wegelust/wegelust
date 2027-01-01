package de.wegelust.poi;

import de.wegelust.geo.Area;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Tile;
import de.wegelust.poi.PoiProvider.Place;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Places from OpenStreetMap. They are the same for all users and belong to regions, which are imported as a whole. */
@Repository
public class PlaceRepository {

	private final JdbcClient jdbc;
	private final JdbcTemplate template;

	PlaceRepository(JdbcClient jdbc, JdbcTemplate template) {
		this.jdbc = jdbc;
		this.template = template;
	}

	/** Each place once, even if it is part of several regions or categories. */
	List<Place> find(Collection<Tile> tiles, Set<PoiType.Category> categories) {
		// the newest data comes first, and supplies before lodgings
		List<Place> found = jdbc.sql("""
				select place.id, type, place.name, opening_hours, website, bike_friendly, tents, lon, lat, radius
				from unnest(:x::integer[], :y::integer[]) as tile (x, y)
				join place on tile_x = tile.x and tile_y = tile.y
				join region on region.id = region_id
				where category = any (:categories::text[])
				order by category desc, data_from desc nulls last, place.id""")
			.param("x", tiles.stream().map(Tile::x).toArray(Integer[]::new))
			.param("y", tiles.stream().map(Tile::y).toArray(Integer[]::new))
			.param("categories", categories.stream().map(PoiType.Category::name).toArray(String[]::new))
			.query(PlaceRepository::toPlace)
			.list();
		Map<String, Place> places = new LinkedHashMap<>();
		found.forEach(place -> places.putIfAbsent(place.id(), place));
		return List.copyOf(places.values());
	}

	/** Each place once, those that suit cyclists come first, then those closest to the center. */
	List<Place> find(Area area, Set<PoiType> types, Coordinate center, int limit) {
		Tile min = Tile.of(new Coordinate(area.west(), area.south()));
		Tile max = Tile.of(new Coordinate(area.east(), area.north()));
		// so many contain the closest ones, even if each is part of all regions and categories
		long categories = types.stream().map(PoiType::category).distinct().count();
		long copies = limit * categories * jdbc.sql("select count(*) from region").query(Long.class).single();
		// sorting all places of a whole country would take long, so first most of them are left out
		return jdbc.sql("""
				select * from (
					select distinct on (place.id) place.id, type, place.name, opening_hours, website, bike_friendly, tents, lon, lat, radius
					from (
						select region_id, id, category
						from place
						where tile_x between :minX and :maxX and tile_y between :minY and :maxY
							and lon between :west and :east and lat between :south and :north
							and type = any (:types::text[])
						order by bike_friendly desc, power((lon - :lon) * cos(radians(:lat)), 2) + power(lat - :lat, 2), id
						limit :copies
					) as closest
					join place using (region_id, id, category)
					join region on region.id = region_id
					order by place.id, data_from desc nulls last
				) as found
				order by bike_friendly desc, power((lon - :lon) * cos(radians(:lat)), 2) + power(lat - :lat, 2), id
				limit :limit""")
			.param("minX", min.x()).param("maxX", max.x())
			.param("minY", min.y()).param("maxY", max.y())
			.param("west", area.west()).param("east", area.east())
			.param("south", area.south()).param("north", area.north())
			.param("types", types.stream().map(PoiType::name).toArray(String[]::new))
			.param("lon", center.lon()).param("lat", center.lat())
			.param("limit", limit).param("copies", copies)
			.query(PlaceRepository::toPlace)
			.list();
	}

	private static Place toPlace(ResultSet rs, int row) throws SQLException {
		return new Place(rs.getString("id"), PoiType.valueOf(rs.getString("type")), rs.getString("name"),
			rs.getString("opening_hours"), rs.getString("website"), rs.getBoolean("bike_friendly"), rs.getBoolean("tents"),
			new Coordinate(rs.getDouble("lon"), rs.getDouble("lat")), rs.getDouble("radius"));
	}

	/** Forgets what has been collected for a region. */
	public void clearCollected() {
		jdbc.sql("truncate place_import").update();
	}

	/** Collects places of the region that is imported. They can not be found yet. */
	public void collect(List<Place> places) {
		template.batchUpdate("""
				insert into place_import (id, category, type, name, opening_hours, website, bike_friendly, tents, lon, lat, radius, tile_x, tile_y)
				values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
			places.stream().map(place -> {
				Tile tile = Tile.of(place.position());
				return new Object[]{place.id(), place.type().category().name(), place.type().name(), place.name(),
					place.openingHours(), place.website(), place.bikeFriendly(), place.tents(), place.position().lon(),
					place.position().lat(), place.radius(), tile.x(), tile.y()};
			}).toList());
	}

	/**
	 * Replaces the places of the region by the collected ones. Has to be part of a transaction.
	 *
	 * @return how many there are
	 */
	public int replace(String region) {
		jdbc.sql("delete from place where region_id = :region").param("region", region).update();
		// a closed way may have been collected as a line and as an area, which is larger if it has several parts
		return jdbc.sql("""
				insert into place (region_id, id, category, type, name, opening_hours, website, bike_friendly, tents, lon, lat, radius,
				  tile_x, tile_y)
				select distinct on (id, category) :region, id, category, type, name, opening_hours, website, bike_friendly, tents,
				  lon, lat, radius, tile_x, tile_y
				from place_import order by id, category, radius desc""")
			.param("region", region)
			.update();
	}
}
