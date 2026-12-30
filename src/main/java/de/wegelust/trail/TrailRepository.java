package de.wegelust.trail;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Tile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Trails from OpenStreetMap. They are the same for all users and belong to regions, which are imported as a whole. */
@Repository
public class TrailRepository {

	/** OpenStreetMap is not more precise. */
	private static final double PRECISION = 1e7;

	private final JdbcClient jdbc;
	private final JdbcTemplate template;

	TrailRepository(JdbcClient jdbc, JdbcTemplate template) {
		this.jdbc = jdbc;
		this.template = template;
	}

	/** Each way once, even if it is part of several regions. */
	List<TrailWay> find(Collection<Tile> tiles, int maxLevel) {
		return jdbc.sql("""
				select distinct on (trail.id) trail.id, trail.name, level, oneway, for_bikes, line
				from unnest(:x::integer[], :y::integer[]) as tile (x, y)
				join trail on tile_x = tile.x and tile_y = tile.y
				join region on region.id = region_id
				where level <= :maxLevel
				order by trail.id, data_from desc nulls last""")
			.param("x", tiles.stream().map(Tile::x).toArray(Integer[]::new))
			.param("y", tiles.stream().map(Tile::y).toArray(Integer[]::new))
			.param("maxLevel", maxLevel)
			.query((rs, _) -> new TrailWay(rs.getLong("id"), rs.getString("name"), rs.getInt("level"), rs.getBoolean("oneway"),
				rs.getBoolean("for_bikes"), toLine((Integer[]) rs.getArray("line").getArray())))
			.list();
	}

	/** Forgets what has been collected for a region. */
	public void clearCollected() {
		jdbc.sql("truncate trail_import").update();
	}

	/** Collects trails of the region that is imported. They can not be found yet. */
	public void collect(List<TrailWay> trails) {
		template.execute((Connection connection) -> {
			try (var statement = connection.prepareStatement("""
					insert into trail_import (id, level, oneway, for_bikes, name, line, tile_x, tile_y)
					values (?, ?, ?, ?, ?, ?, ?, ?)""")) {
				for (TrailWay trail : trails) {
					Tile tile = Tile.of(trail.line().get(trail.line().size() / 2));
					statement.setLong(1, trail.id());
					statement.setInt(2, trail.level());
					statement.setBoolean(3, trail.oneway());
					statement.setBoolean(4, trail.forBikes());
					statement.setString(5, trail.name());
					statement.setArray(6, connection.createArrayOf("integer", toNumbers(trail.line())));
					statement.setInt(7, tile.x());
					statement.setInt(8, tile.y());
					statement.addBatch();
				}
				return statement.executeBatch();
			}
		});
	}

	/**
	 * Replaces the trails of the region by the collected ones. Has to be part of a transaction.
	 *
	 * @return how many there are
	 */
	public int replace(String region) {
		jdbc.sql("delete from trail where region_id = :region").param("region", region).update();
		return jdbc.sql("""
				insert into trail (region_id, id, level, oneway, for_bikes, name, line, tile_x, tile_y)
				select distinct on (id) :region, id, level, oneway, for_bikes, name, line, tile_x, tile_y
				from trail_import order by id""")
			.param("region", region)
			.update();
	}

	private static Integer[] toNumbers(List<Coordinate> line) {
		return line.stream().flatMap(point -> java.util.stream.Stream.of(point.lon(), point.lat()))
			.map(value -> (int) Math.round(value * PRECISION)).toArray(Integer[]::new);
	}

	private static List<Coordinate> toLine(Integer[] numbers) {
		List<Coordinate> line = new ArrayList<>(numbers.length / 2);
		for (int i = 0; i < numbers.length; i += 2) {
			line.add(new Coordinate(numbers[i] / PRECISION, numbers[i + 1] / PRECISION));
		}
		return line;
	}
}
