package de.radtour.recording;

import de.radtour.geo.Coordinate;
import de.radtour.geo.CoordinateJson;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.sql.Types;
import java.util.List;
import java.util.Optional;

/** Rides that actually took place. */
@Repository
public class RecordingRepository {

	private final JdbcClient jdbc;
	private final CoordinateJson coordinateJson;
	private final ApplicationEventPublisher events;

	RecordingRepository(JdbcClient jdbc, CoordinateJson coordinateJson, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.coordinateJson = coordinateJson;
		this.events = events;
	}

	public List<RecordingSummary> findAll() {
		return jdbc.sql("""
				select id, name, started_at, distance_meters, ascent_meters
				from recording order by started_at desc nulls last, id desc""")
			.query(RecordingSummary.class)
			.list();
	}

	public List<List<Coordinate>> findAllCoordinates() {
		return jdbc.sql("select coordinates from recording order by id")
			.query((rs, _) -> coordinateJson.read(rs.getString("coordinates")))
			.list();
	}

	public Optional<List<Coordinate>> findCoordinates(long id) {
		return jdbc.sql("select coordinates from recording where id = :id")
			.param("id", id)
			.query((rs, _) -> coordinateJson.read(rs.getString("coordinates")))
			.optional();
	}

	/** @return false if the same ride has been imported before */
	public boolean insert(String name, @Nullable Instant startedAt, List<Coordinate> coordinates, double distance,
						  double ascent, String hash) {
		boolean inserted = jdbc.sql("""
				insert into recording (name, started_at, coordinates, distance_meters, ascent_meters, content_hash)
				values (:name, :startedAt, :coordinates::jsonb, :distance, :ascent, :hash)
				on conflict (content_hash) do nothing""")
			.param("name", name)
			.param("startedAt", startedAt == null ? null : startedAt.atOffset(ZoneOffset.UTC),
				Types.TIMESTAMP_WITH_TIMEZONE)
			.param("coordinates", coordinateJson.write(coordinates))
			.param("distance", distance)
			.param("ascent", ascent)
			.param("hash", hash)
			.update() == 1;
		if (inserted) {
			events.publishEvent(new RecordingsChanged());
		}
		return inserted;
	}

	public void delete(long id) {
		jdbc.sql("delete from recording where id = :id").param("id", id).update();
		events.publishEvent(new RecordingsChanged());
	}
}
