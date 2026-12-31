package de.wegelust.recording;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.CoordinateJson;
import de.wegelust.geo.SimplifiedLines;
import de.wegelust.routing.Bike;
import de.wegelust.routing.SurfaceSection;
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
import java.util.SortedMap;

/** Rides that actually took place. */
@Repository
public class RecordingRepository {

	private final JdbcClient jdbc;
	private final CoordinateJson coordinateJson;
	private final SimplifiedLines simplifiedLines;
	private final JsonMapper mapper;
	private final ApplicationEventPublisher events;

	RecordingRepository(JdbcClient jdbc, CoordinateJson coordinateJson, SimplifiedLines simplifiedLines,
						JsonMapper mapper, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.coordinateJson = coordinateJson;
		this.simplifiedLines = simplifiedLines;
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

	/** Where the rides of the year before the latest one have started and ended, the oldest first. */
	public List<RideEnds> findEndsOfLastYear(long userId) {
		return jdbc.sql("""
				select started_at, simplified -> 0 ->> 0 as start_lon, simplified -> 0 ->> 1 as start_lat,
				  simplified -> -1 ->> 0 as end_lon, simplified -> -1 ->> 1 as end_lat
				from recording where user_id = :userId and jsonb_array_length(simplified) > 1
				  and started_at > (select max(started_at) from recording where user_id = :userId) - interval '365 days'
				order by started_at, id""")
			.param("userId", userId)
			.query((rs, _) -> new RideEnds(rs.getTimestamp("started_at").toInstant(),
				new Coordinate(rs.getDouble("start_lon"), rs.getDouble("start_lat")),
				new Coordinate(rs.getDouble("end_lon"), rs.getDouble("end_lat"))))
			.list();
	}

	/** Like the coordinates, but with few points. */
	public Map<Long, List<Coordinate>> findAllSimplified(long userId) {
		return simplifiedLines.findAll("recording", userId);
	}

	/** Tells which lines have changed, by id. */
	public SortedMap<Long, String> findLineHashes(long userId) {
		return simplifiedLines.findHashes("recording", userId);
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
				select id, name, bike, started_at, coordinates, times, distance_meters, ascent_meters, surfaces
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
					rs.getDouble("ascent_meters"),
					rs.getString("surfaces") == null ? null
						: Arrays.asList(mapper.readValue(rs.getString("surfaces"), SurfaceSection[].class)));
			})
			.optional();
	}

	/** The uploaded file. Empty if it was not a GPX file, contained other tracks as well, or was imported before files were kept. */
	public Optional<byte[]> findGpx(long userId, long id) {
		return findFile(userId, id, "gpx");
	}

	/** The uploaded file, empty if it was not a FIT file. */
	public Optional<byte[]> findFit(long userId, long id) {
		return findFile(userId, id, "fit");
	}

	private Optional<byte[]> findFile(long userId, long id, String column) {
		return jdbc.sql("select " + column + " from recording where user_id = :userId and id = :id and " + column + " is not null")
			.param("userId", userId)
			.param("id", id)
			.query((rs, _) -> rs.getBytes(1))
			.optional();
	}

	public Optional<Long> findByHash(long userId, String hash) {
		return jdbc.sql("select id from recording where user_id = :userId and content_hash = :hash")
			.param("userId", userId).param("hash", hash).query(Long.class).optional();
	}

	/** Recordings that were made at the same time, for at least half of the shorter one. */
	public List<Overlap> findOverlapping(long userId, Instant start, Instant end) {
		return jdbc.sql("""
				select id, fit is not null as fit, greatest(started_at, :start) as common_start, least(ended_at, :end) as common_end
				from recording
				where user_id = :userId and started_at < :end and ended_at > :start and ended_at > started_at
				  and 2 * (least(ended_at, :end) - greatest(started_at, :start)) >= least(ended_at - started_at, :end - :start)
				order by id""")
			.param("userId", userId)
			.param("start", start.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("end", end.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
			.query((rs, _) -> new Overlap(rs.getLong("id"), rs.getBoolean("fit"),
				rs.getObject("common_start", OffsetDateTime.class).toInstant(),
				rs.getObject("common_end", OffsetDateTime.class).toInstant()))
			.list();
	}

	/**
	 * @param fit  whether it comes from a FIT file
	 * @param from the time that both have in common, likewise until
	 */
	public record Overlap(long id, boolean fit, Instant from, Instant until) {
	}

	/** A better recording of the same ride. The user may have changed the name and the bike, so they stay. */
	public void replace(long userId, long id, NewRecording recording) {
		withValues(jdbc.sql("""
				update recording set started_at = :startedAt, ended_at = :endedAt, coordinates = :coordinates::jsonb,
				  simplified = :simplified::jsonb,
				  times = :times::jsonb, distance_meters = :distance, ascent_meters = :ascent, moving_seconds = :moving,
				  gpx = :gpx, fit = :fit, content_hash = :hash, surfaces = null
				where user_id = :userId and id = :id"""), userId, recording)
			.param("id", id)
			.update();
		events.publishEvent(new RecordingsChanged(userId));
	}

	/** @return the id, or empty if the same ride has been imported before */
	public Optional<Long> insert(long userId, NewRecording recording) {
		Optional<Long> id = withValues(jdbc.sql("""
				insert into recording (user_id, name, bike, started_at, ended_at, coordinates, simplified, times, distance_meters, ascent_meters,
				  moving_seconds, gpx, fit, content_hash)
				values (:userId, :name, :bike, :startedAt, :endedAt, :coordinates::jsonb, :simplified::jsonb, :times::jsonb, :distance, :ascent, :moving,
				  :gpx, :fit, :hash)
				on conflict (user_id, content_hash) do nothing
				returning id"""), userId, recording)
			.param("name", recording.name())
			.param("bike", recording.bike().name())
			.query(Long.class)
			.optional();
		if (id.isPresent()) {
			events.publishEvent(new RecordingsChanged(userId));
		}
		return id;
	}

	private JdbcClient.StatementSpec withValues(JdbcClient.StatementSpec statement, long userId, NewRecording recording) {
		return statement
			.param("userId", userId)
			.param("startedAt", toOffset(recording.startedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("endedAt", toOffset(recording.endedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("coordinates", coordinateJson.write(recording.coordinates()))
			.param("simplified", simplifiedLines.write(recording.coordinates()))
			.param("times", writeTimes(recording.times()), Types.VARCHAR)
			.param("distance", recording.distanceMeters())
			.param("ascent", recording.ascentMeters())
			.param("moving", recording.moving() == null ? null : recording.moving().toSeconds(), Types.BIGINT)
			.param("gpx", recording.gpx(), Types.BINARY)
			.param("fit", recording.fit(), Types.BINARY)
			.param("hash", recording.hash());
	}

	private static @Nullable OffsetDateTime toOffset(@Nullable Instant time) {
		return time == null ? null : time.atOffset(ZoneOffset.UTC);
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

	/** Mountain bikes use other ways, so their surfaces have to be found again. */
	public void changeBike(long userId, long id, Bike bike) {
		jdbc.sql("""
				update recording set bike = :bike, surfaces = case when (bike = 'MTB') = (:bike = 'MTB') then surfaces end
				where user_id = :userId and id = :id""")
			.param("userId", userId).param("id", id).param("bike", bike.name()).update();
		events.publishEvent(new RecordingsChanged(userId, false));
	}

	public void delete(long userId, long id) {
		jdbc.sql("delete from recording where user_id = :userId and id = :id")
			.param("userId", userId).param("id", id).update();
		events.publishEvent(new RecordingsChanged(userId));
	}
}
