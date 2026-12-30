package de.wegelust.surface;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.CoordinateJson;
import de.wegelust.routing.Bike;
import de.wegelust.routing.SurfaceSection;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Types;
import java.util.List;
import java.util.Optional;

/** Imported tours and rides whose surfaces still have to be found. Those of planned tours come with their route. */
@Repository
class SurfaceRepository {

	private static final String PENDING = """
		(select true as tour, id, user_id, bike, content_hash from tour where surfaces is null and mode = 'IMPORTED'
		 union all
		 select false, id, user_id, bike, content_hash from recording where surfaces is null) pending
		""";

	private final JdbcClient jdbc;
	private final CoordinateJson coordinateJson;
	private final JsonMapper mapper;

	SurfaceRepository(JdbcClient jdbc, CoordinateJson coordinateJson, JsonMapper mapper) {
		this.jdbc = jdbc;
		this.coordinateJson = coordinateJson;
		this.mapper = mapper;
	}

	/** The newest line of the next user after this one, so that everybody gets their turn. */
	Optional<PendingLine> findNext(long afterUserId) {
		return jdbc.sql("select * from " + PENDING + " order by user_id > :user desc, user_id, id desc, tour limit 1")
			.param("user", afterUserId).query(PendingLine.class).optional();
	}

	Optional<PendingLine> find(SurfaceQueue.Key key) {
		return jdbc.sql("select * from " + PENDING + " where tour = :tour and id = :id")
			.param("tour", key.tour()).param("id", key.id()).query(PendingLine.class).optional();
	}

	/** Empty if it has been deleted. */
	Optional<List<Coordinate>> findCoordinates(PendingLine line) {
		return jdbc.sql("select coordinates from " + line.table() + " where id = :id")
			.param("id", line.id()).query((rs, _) -> coordinateJson.read(rs.getString(1))).optional();
	}

	/** Empty if the user has no such line. */
	Optional<Surfaces> findSurfaces(long userId, SurfaceQueue.Key key) {
		return jdbc.sql("select surfaces from " + (key.tour() ? "tour" : "recording") + " where user_id = :user and id = :id")
			.param("user", userId).param("id", key.id())
			.query((rs, _) -> {
				String surfaces = rs.getString(1);
				return new Surfaces(surfaces == null ? null : List.of(mapper.readValue(surfaces, SurfaceSection[].class)));
			}).optional();
	}

	/** Does nothing if the line has been replaced in the meantime. */
	void save(PendingLine line, List<SurfaceSection> surfaces) {
		jdbc.sql("update " + line.table() + " set surfaces = :surfaces::jsonb where id = :id and surfaces is null"
				+ " and bike = :bike and content_hash is not distinct from :hash")
			.param("bike", line.bike().name())
			.param("id", line.id())
			.param("hash", line.contentHash(), Types.VARCHAR)
			.param("surfaces", mapper.writeValueAsString(surfaces))
			.update();
	}

	/** @param tour whether it is a tour or a ride */
	record PendingLine(boolean tour, long id, long userId, Bike bike, @Nullable String contentHash) {

		private String table() {
			return tour ? "tour" : "recording";
		}
	}
}
