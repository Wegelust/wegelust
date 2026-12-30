package de.wegelust.geo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.HashMap;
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
		return coordinateJson.write(simplify(coordinates));
	}

	static List<Coordinate> simplify(List<Coordinate> coordinates) {
		return Geo.simplify(coordinates, TOLERANCE_METERS, MAX_GAP_METERS).stream()
			.map(point -> new Coordinate(point.lon(), point.lat()))
			.toList();
	}

	/**
	 * All lines of a user by id. Those that were stored before there were simplified ones are added.
	 *
	 * @param table with the columns coordinates and simplified
	 */
	public Map<Long, List<Coordinate>> findAll(String table, long userId) {
		Map<Long, List<Coordinate>> lines = new LinkedHashMap<>();
		Map<Long, List<Coordinate>> missing = new HashMap<>();
		jdbc.sql("select id, simplified, case when simplified is null then coordinates end as coordinates from " + table
				+ " where user_id = :userId order by id")
			.param("userId", userId)
			.query(rs -> {
				long id = rs.getLong("id");
				String simplified = rs.getString("simplified");
				if (simplified == null) {
					missing.put(id, simplify(coordinateJson.read(rs.getString("coordinates"))));
				}
				lines.put(id, simplified == null ? missing.get(id) : coordinateJson.read(simplified));
			});
		// not while reading the rows, that would need a second connection. A line that was changed since then has a new one.
		missing.forEach((id, line) ->
			jdbc.sql("update " + table + " set simplified = :simplified::jsonb where id = :id and simplified is null")
				.param("simplified", coordinateJson.write(line))
				.param("id", id)
				.update());
		return lines;
	}
}
