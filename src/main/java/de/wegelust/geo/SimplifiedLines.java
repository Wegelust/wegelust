package de.wegelust.geo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/** Lines for maps with many tours, stored next to the exact ones because reading all of those takes long. */
@Component
public class SimplifiedLines {

	private static final double TOLERANCE_METERS = 5;
	private static final double OVERVIEW_TOLERANCE_METERS = 20;
	/** Straight parts would otherwise look like jumps in a recording, see {@link Grid#resample(List)}. */
	private static final double MAX_GAP_METERS = 500;

	private final JdbcClient jdbc;
	private final CoordinateJson coordinateJson;

	SimplifiedLines(JdbcClient jdbc, CoordinateJson coordinateJson) {
		this.jdbc = jdbc;
		this.coordinateJson = coordinateJson;
	}

	/** What has to be stored together with the coordinates. */
	public String write(List<Coordinate> coordinates) {
		return coordinateJson.write(Geo.simplify(coordinates, TOLERANCE_METERS, MAX_GAP_METERS).stream()
			.map(point -> new Coordinate(point.lon(), point.lat()))
			.toList());
	}

	/**
	 * All lines of a user by id.
	 *
	 * @param table with the column simplified
	 */
	public Map<Long, List<Coordinate>> findAll(String table, long userId) {
		Map<Long, List<Coordinate>> lines = new LinkedHashMap<>();
		jdbc.sql("select id, simplified from " + table + " where user_id = :userId order by id")
			.param("userId", userId)
			.query(rs -> {
				lines.put(rs.getLong("id"), coordinateJson.read(rs.getString("simplified")));
			});
		return lines;
	}

	/** Tells which lines of a user have changed, by id. */
	public SortedMap<Long, String> findHashes(String table, long userId) {
		SortedMap<Long, String> hashes = new TreeMap<>();
		jdbc.sql("select id, line_hash from " + table + " where user_id = :userId")
			.param("userId", userId)
			.query(rs -> {
				hashes.put(rs.getLong("id"), rs.getString("line_hash"));
			});
		return hashes;
	}

	/** For a map with all lines, where nobody sees the difference and which should be there quickly. */
	public static List<Coordinate> forOverview(List<Coordinate> simplified) {
		return Geo.simplify(simplified, OVERVIEW_TOLERANCE_METERS, Double.MAX_VALUE);
	}
}
