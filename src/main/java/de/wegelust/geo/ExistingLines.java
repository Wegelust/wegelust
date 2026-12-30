package de.wegelust.geo;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Simplifies the lines of tours and recordings from before V24, which has to be done before the first request.
 * Can be deleted together with its test as soon as it has run everywhere.
 */
@Component
class ExistingLines {

	private static final Logger LOG = LoggerFactory.getLogger(ExistingLines.class);

	private final JdbcClient jdbc;
	private final CoordinateJson coordinateJson;
	private final SimplifiedLines simplifiedLines;

	ExistingLines(JdbcClient jdbc, CoordinateJson coordinateJson, SimplifiedLines simplifiedLines) {
		this.jdbc = jdbc;
		this.coordinateJson = coordinateJson;
		this.simplifiedLines = simplifiedLines;
	}

	@PostConstruct
	void simplify() {
		simplify("tour");
		simplify("recording");
	}

	/** One after the other, because all of them may not fit into the memory. Continues where it was interrupted. */
	private void simplify(String table) {
		List<Long> ids = jdbc.sql("select id from " + table + " where simplified is null").query(Long.class).list();
		if (ids.isEmpty()) {
			return;
		}
		LOG.info("Simplifying the lines of {} rows in the table {}", ids.size(), table);
		for (long id : ids) {
			String coordinates = jdbc.sql("select coordinates from " + table + " where id = :id")
				.param("id", id).query(String.class).single();
			jdbc.sql("update " + table + " set simplified = :simplified::jsonb where id = :id")
				.param("simplified", simplifiedLines.write(coordinateJson.read(coordinates)))
				.param("id", id)
				.update();
		}
		LOG.info("Simplified the lines in the table {}", table);
	}
}
