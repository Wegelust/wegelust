package de.wegelust.recording;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.CoordinateJson;
import de.wegelust.routing.Bike;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Rides that actually took place. */
@Repository
public class RecordingRepository {

	private final JdbcClient jdbc;
	private final CoordinateJson coordinateJson;
	private final JsonMapper mapper;
	private final ApplicationEventPublisher events;

	RecordingRepository(JdbcClient jdbc, CoordinateJson coordinateJson, JsonMapper mapper,
						ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.coordinateJson = coordinateJson;
		this.mapper = mapper;
		this.events = events;
	}

	public List<RecordingSummary> findAll(long userId) {
		return jdbc.sql("""
				select id, name, bike, started_at, distance_meters, ascent_meters, moving_seconds
				from recording where user_id = :userId order by started_at desc nulls last, id desc""")
			.param("userId", userId)
			.query(RecordingSummary.class)
			.list();
	}

	/** The lines of all recordings by id. */
	public Map<Long, List<Coordinate>> findAllCoordinates(long userId) {
		Map<Long, List<Coordinate>> lines = new LinkedHashMap<>();
		jdbc.sql("select id, coordinates from recording where user_id = :userId order by id")
			.param("userId", userId)
			.query(rs -> {
				lines.put(rs.getLong("id"), coordinateJson.read(rs.getString("coordinates")));
			});
		return lines;
	}

	/** The lines of the recordings with this bike. */
	public List<List<Coordinate>> findCoordinates(long userId, Bike bike) {
		return jdbc.sql("select coordinates from recording where user_id = :userId and bike = :bike order by id")
			.param("userId", userId)
			.param("bike", bike.name())
			.query((rs, _) -> coordinateJson.read(rs.getString("coordinates")))
			.list();
	}

	public Optional<Recording> findById(long userId, long id) {
		return jdbc.sql("""
				select id, name, bike, started_at, coordinates, times, distance_meters, ascent_meters
				from recording where user_id = :userId and id = :id""")
			.param("userId", userId)
			.param("id", id)
			.query((rs, _) -> {
				OffsetDateTime startedAt = rs.getObject("started_at", OffsetDateTime.class);
				return new Recording(
					rs.getLong("id"),
					rs.getString("name"),
					Bike.valueOf(rs.getString("bike")),
					startedAt == null ? null : startedAt.toInstant(),
					coordinateJson.read(rs.getString("coordinates")),
					readTimes(rs.getString("times")),
					rs.getDouble("distance_meters"),
					rs.getDouble("ascent_meters"));
			})
			.optional();
	}

	/** The uploaded file. Empty if it contained other tracks as well, or was imported before files were kept. */
	public Optional<byte[]> findGpx(long userId, long id) {
		return jdbc.sql("select gpx from recording where user_id = :userId and id = :id and gpx is not null")
			.param("userId", userId)
			.param("id", id)
			.query((rs, _) -> rs.getBytes("gpx"))
			.optional();
	}

	/** @return the id, or empty if the same ride has been imported before */
	public Optional<Long> insert(long userId, NewRecording recording) {
		Instant startedAt = recording.startedAt();
		Optional<Long> id = jdbc.sql("""
				insert into recording (user_id, name, bike, started_at, coordinates, times, distance_meters, ascent_meters,
				  moving_seconds, gpx, content_hash)
				values (:userId, :name, :bike, :startedAt, :coordinates::jsonb, :times::jsonb, :distance, :ascent, :moving, :gpx, :hash)
				on conflict (user_id, content_hash) do nothing
				returning id""")
			.param("userId", userId)
			.param("name", recording.name())
			.param("bike", recording.bike().name())
			.param("startedAt", startedAt == null ? null : startedAt.atOffset(ZoneOffset.UTC),
				Types.TIMESTAMP_WITH_TIMEZONE)
			.param("coordinates", coordinateJson.write(recording.coordinates()))
			.param("times", writeTimes(recording.times()), Types.VARCHAR)
			.param("distance", recording.distanceMeters())
			.param("ascent", recording.ascentMeters())
			.param("moving", recording.moving() == null ? null : recording.moving().toSeconds(), Types.BIGINT)
			.param("gpx", recording.gpx(), Types.BINARY)
			.param("hash", recording.hash())
			.query(Long.class)
			.optional();
		if (id.isPresent()) {
			events.publishEvent(new RecordingsChanged(userId));
		}
		return id;
	}

	private @Nullable String writeTimes(List<@Nullable Instant> times) {
		return times.stream().allMatch(Objects::isNull) ? null
			: mapper.writeValueAsString(times.stream().map(time -> time == null ? null : time.getEpochSecond()).toList());
	}

	private List<@Nullable Instant> readTimes(@Nullable String json) {
		return json == null ? List.of()
			: Arrays.stream(mapper.readValue(json, Long[].class))
				.map(seconds -> seconds == null ? null : Instant.ofEpochSecond(seconds))
				.toList();
	}

	public void rename(long userId, long id, String name) {
		jdbc.sql("update recording set name = :name where user_id = :userId and id = :id")
			.param("userId", userId).param("id", id).param("name", name).update();
	}

	public void changeBike(long userId, long id, Bike bike) {
		jdbc.sql("update recording set bike = :bike where user_id = :userId and id = :id")
			.param("userId", userId).param("id", id).param("bike", bike.name()).update();
		events.publishEvent(new RecordingsChanged(userId));
	}

	public void delete(long userId, long id) {
		jdbc.sql("delete from recording where user_id = :userId and id = :id")
			.param("userId", userId).param("id", id).update();
		events.publishEvent(new RecordingsChanged(userId));
	}
}
