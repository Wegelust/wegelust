package de.wegelust.geo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lines for maps with many tours, stored next to the exact ones because reading all of those takes long. */
@Component
public class SimplifiedLines {

	private static final double TOLERANCE_METERS = 5;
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
}
