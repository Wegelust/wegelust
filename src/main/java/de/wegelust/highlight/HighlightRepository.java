package de.wegelust.highlight;

import de.wegelust.poi.PoiRepository;
import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Locale;

/** Each highlight is stored once for a user. Tours refer to it, recordings keep a copy as well. */
@Repository
public class HighlightRepository {

	private final JdbcClient jdbc;
	private final PoiRepository pois;

	HighlightRepository(JdbcClient jdbc, PoiRepository pois) {
		this.jdbc = jdbc;
		this.pois = pois;
	}

	public List<Highlight> findByTour(long userId, long tourId) {
		return jdbc.sql("""
				select h.id, h.name, h.poi_type, h.lon, h.lat from highlight h join tour_highlight t on t.highlight_id = h.id
				where h.user_id = :userId and t.tour_id = :tourId order by h.id""")
			.param("userId", userId).param("tourId", tourId)
			.query((rs, _) -> read(rs, "highlight/")).list();
	}

	/** As they were when the recording was imported. */
	public List<Highlight> findByRecording(long userId, long recordingId) {
		return jdbc.sql("""
				select h.id, h.name, h.poi_type, h.lon, h.lat from recording_highlight h join recording r on r.id = h.recording_id
				where r.user_id = :userId and r.id = :recordingId order by h.id""")
			.param("userId", userId).param("recordingId", recordingId)
			.query((rs, _) -> read(rs, "highlight/ridden/")).list();
	}

	private static Highlight read(ResultSet rs, String prefix) throws SQLException {
		String type = rs.getString("poi_type");
		return new Highlight(prefix + rs.getLong("id"), rs.getString("name"), type == null ? null : PoiType.valueOf(type),
			rs.getDouble("lon"), rs.getDouble("lat"));
	}

	/** The tour has been changed where it comes from. */
	@Transactional
	public void replaceInTour(long userId, long tourId, List<Highlight> highlights) {
		pois.lock(userId);
		jdbc.sql("delete from tour_highlight where tour_id = (select id from tour where user_id = :userId and id = :tourId)")
			.param("userId", userId).param("tourId", tourId).update();
		addToTour(userId, tourId, highlights);
		deleteUnused(userId);
	}

	/** Those the tour already has stay. */
	@Transactional
	public void addToTour(long userId, long tourId, List<Highlight> highlights) {
		pois.lock(userId);
		for (Highlight highlight : highlights) {
			jdbc.sql("""
					insert into tour_highlight (tour_id, highlight_id)
					select id, :highlightId from tour where user_id = :userId and id = :tourId
					on conflict do nothing""")
				.param("userId", userId).param("tourId", tourId).param("highlightId", findOrCreate(userId, highlight)).update();
		}
	}

	/** Those the recording already has stay as they are. */
	@Transactional
	public void addToRecording(long userId, long recordingId, List<Highlight> highlights) {
		pois.lock(userId);
		for (Highlight highlight : highlights) {
			jdbc.sql("""
					insert into recording_highlight (recording_id, highlight_id, name, poi_type, lon, lat)
					select r.id, h.id, h.name, h.poi_type, h.lon, h.lat from recording r, highlight h
					where r.user_id = :userId and r.id = :recordingId and h.id = :highlightId
					on conflict do nothing""")
				.param("userId", userId).param("recordingId", recordingId).param("highlightId", findOrCreate(userId, highlight))
				.update();
		}
	}

	/** The highlights of a ride, for a plan that is made from it. */
	@Transactional
	public void copyToTour(long userId, long recordingId, long tourId) {
		pois.lock(userId);
		jdbc.sql("""
				insert into tour_highlight (tour_id, highlight_id)
				select t.id, h.highlight_id from tour t, recording r join recording_highlight h on h.recording_id = r.id
				where t.user_id = :userId and t.id = :tourId and r.user_id = :userId and r.id = :recordingId
				  and h.highlight_id is not null
				on conflict do nothing""")
			.param("userId", userId).param("tourId", tourId).param("recordingId", recordingId).update();
	}

	/** Recognizes it by its position. The user may have changed the rest. */
	private long findOrCreate(long userId, Highlight highlight) {
		return jdbc.sql("""
				insert into highlight (user_id, name, poi_type, lon, lat, import_key)
				values (:userId, :name, :poiType, :lon, :lat, :key)
				on conflict (user_id, import_key) do update set import_key = excluded.import_key
				returning id""")
			.param("userId", userId)
			.param("name", highlight.name())
			.param("poiType", nameOf(highlight.poiType()), Types.VARCHAR)
			.param("lon", highlight.lon())
			.param("lat", highlight.lat())
			// about one meter
			.param("key", String.format(Locale.ROOT, "%.5f,%.5f", highlight.lon(), highlight.lat()))
			.query(Long.class).single();
	}

	private static @Nullable String nameOf(@Nullable PoiType type) {
		return type == null ? null : type.name();
	}

	/** Those without a tour or recording. As long as highlights are only shown there, nobody could find or delete them. */
	@Transactional
	public void deleteUnused(long userId) {
		pois.lock(userId);
		jdbc.sql("""
				delete from highlight h where user_id = :userId
				  and not exists (select from tour_highlight t where t.highlight_id = h.id)
				  and not exists (select from recording_highlight r where r.highlight_id = h.id)""")
			.param("userId", userId).update();
	}
}
