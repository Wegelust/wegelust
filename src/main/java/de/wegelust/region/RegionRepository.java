package de.wegelust.region;

import de.wegelust.poi.PlaceRepository;
import de.wegelust.region.Region.State;
import de.wegelust.trail.TrailRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Repository
class RegionRepository {

	private static final String COLUMNS = "id, name, state, error, requested_at, imported_at, data_from, place_count";

	private final JdbcClient jdbc;
	private final PlaceRepository places;
	private final TrailRepository trails;
	private final TransactionTemplate transaction;
	private final ApplicationEventPublisher events;

	RegionRepository(JdbcClient jdbc, PlaceRepository places, TrailRepository trails, TransactionTemplate transaction,
					 ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.places = places;
		this.trails = trails;
		this.transaction = transaction;
		this.events = events;
	}

	List<Region> findAll() {
		return jdbc.sql("select " + COLUMNS + " from region order by name, id").query(Region.class).list();
	}

	/** All regions with places. */
	List<Outlined> findOutlined() {
		return jdbc.sql("select id, name, outline from region where outline is not null order by name, id").query(Outlined.class).list();
	}

	List<Area> findAreas() {
		return jdbc.sql("""
				select outline, trail_count is not null as with_trails, state in ('WAITING', 'RUNNING') as importing
				from region""")
			.query(Area.class).list();
	}

	/** Whether this is the first time somebody asks. */
	boolean requestDefaults() {
		return jdbc.sql("insert into default_regions_requested (id) values (true) on conflict do nothing").update() > 0;
	}

	/** Lets a new or a known region wait for its import. */
	void request(String id, String name) {
		jdbc.sql("""
				insert into region (id, name) values (:id, :name)
				on conflict (id) do update set state = 'WAITING', error = null, requested_at = now()
				where region.state <> 'RUNNING'""")
			.param("id", id).param("name", name).update();
	}

	void rename(String id, String name) {
		jdbc.sql("update region set name = :name where id = :id").param("id", id).param("name", name).update();
	}

	void requestAll() {
		jdbc.sql("update region set state = 'WAITING', error = null, requested_at = now() where state in ('DONE', 'FAILED')").update();
	}

	/** Imports that seem to be running although none is, because of a restart or an error, begin again. */
	void requestInterrupted() {
		jdbc.sql("update region set state = 'WAITING' where state = 'RUNNING'").update();
	}

	Optional<Region> findNext() {
		return jdbc.sql("select " + COLUMNS + " from region where state = 'WAITING' order by requested_at, id limit 1")
			.query(Region.class).optional();
	}

	void setState(String id, State state, @Nullable String error) {
		jdbc.sql("update region set state = :state, error = :error where id = :id")
			.param("id", id).param("state", state.name()).param("error", error, Types.VARCHAR).update();
	}

	/** Replaces the places and trails by those that have been collected. Until then the previous ones can be found. */
	void complete(String id, String outline, @Nullable Instant dataFrom) {
		transaction.executeWithoutResult(_ -> {
			// the region may have been removed in the meantime, the lock prevents that from now on
			if (jdbc.sql("select id from region where id = :id for update").param("id", id).query(String.class).optional().isEmpty()) {
				return;
			}
			int count = places.replace(id);
			int trailCount = trails.replace(id);
			jdbc.sql("""
					update region set state = 'DONE', error = null, imported_at = now(), data_from = :dataFrom,
					  place_count = :count, trail_count = :trailCount, outline = :outline where id = :id""")
				.param("id", id)
				.param("dataFrom", dataFrom == null ? null : dataFrom.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
				.param("count", count)
				.param("trailCount", trailCount)
				.param("outline", outline)
				.update();
		});
		events.publishEvent(new RegionsChanged());
	}

	void delete(String id) {
		jdbc.sql("delete from region where id = :id").param("id", id).update();
		events.publishEvent(new RegionsChanged());
	}

	/** @param outline in the format of Osmosis */
	record Outlined(String id, String name, String outline) {
	}

	/** @param outline null until the first import is complete */
	record Area(@Nullable String outline, boolean withTrails, boolean importing) {
	}
}
