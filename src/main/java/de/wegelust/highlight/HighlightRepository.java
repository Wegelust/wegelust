package de.wegelust.highlight;

import de.wegelust.geo.Coordinate;
import de.wegelust.highlight.OwnHighlight.LinkedPoi;
import de.wegelust.highlight.OwnHighlight.Problem;
import de.wegelust.poi.PoiRepository;
import de.wegelust.poi.PoiType;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Each highlight is stored once for a user. Tours refer to it, recordings keep a copy as well. */
@Repository
public class HighlightRepository {

	private static final String OWN = """
		select h.*, (select username from app_user u where u.id = h.user_id) as creator,
		  (select count(*) from tour_highlight th join tour t on t.id = th.tour_id
		    where th.highlight_id = h.id and t.user_id = h.user_id) as tours,
		  array(select r.text from highlight_report r where r.highlight_id = h.id and not r.answered order by r.created_at) as reports,
		  array(select r.text from highlight_report r where r.highlight_id = h.id and r.answered order by r.created_at) as answered_reports,
		  array(select p.id from picture p where p.highlight_id = h.id and p.content is not null order by p.id) as pictures
		from highlight h""";

	/**
	 * Whether the user :userId may see the highlight h. Everybody can use the demo account, so it does not show what others share.
	 */
	public static final String VISIBLE = """
		(h.user_id = :userId or h.visibility = 'PUBLIC'
		  and not exists (select from app_user demo where demo.id = :userId and demo.role = 'DEMO'))""";

	private static final String SEEN = """
		select h.id, h.name, h.description, h.poi_type, h.lon, h.lat, h.archived_at is not null as archived,
		  h.user_id is distinct from :userId as from_others,
		  case when h.user_id <> :userId then (select username from app_user u where u.id = h.user_id) end as creator,
		  exists (select from highlight_report r where r.highlight_id = h.id and r.user_id = :userId) as reported,
		  array(select p.id from picture p where p.highlight_id = h.id and p.content is not null order by p.id) as pictures
		from highlight h
		""";

	private final JdbcClient jdbc;
	private final PoiRepository pois;

	HighlightRepository(JdbcClient jdbc, PoiRepository pois) {
		this.jdbc = jdbc;
		this.pois = pois;
	}

	public List<Highlight> findByTour(long userId, long tourId) {
		return jdbc.sql(SEEN + """
				join tour_highlight th on th.highlight_id = h.id join tour t on t.id = th.tour_id
				where t.user_id = :userId and t.id = :tourId and\s""" + VISIBLE + " order by h.id")
			.param("userId", userId).param("tourId", tourId)
			.query((rs, _) -> seen(rs)).list();
	}

	/** What others have shared, except what does not exist any longer. */
	List<SharedHighlight> findShared(long userId) {
		return jdbc.sql(SEEN + "where h.user_id is distinct from :userId and h.archived_at is null and " + VISIBLE + " order by lower(h.name), h.id")
			.param("userId", userId)
			.query((rs, _) -> new SharedHighlight(rs.getLong("id"), seen(rs), rs.getBoolean("reported"))).list();
	}

	private static Highlight seen(ResultSet rs) throws SQLException {
		return new Highlight(Highlight.idOf(rs.getLong("id")), rs.getString("name"), rs.getString("description"), type(rs),
			rs.getDouble("lon"), rs.getDouble("lat"), rs.getBoolean("archived"), pictures(rs), rs.getBoolean("from_others"),
			rs.getString("creator"));
	}

	/** As they were when the recording was imported. */
	public List<Highlight> findByRecording(long userId, long recordingId) {
		return jdbc.sql("""
				select h.id, h.name, h.poi_type, h.lon, h.lat from recording_highlight h join recording r on r.id = h.recording_id
				where r.user_id = :userId and r.id = :recordingId order by h.id""")
			.param("userId", userId).param("recordingId", recordingId)
			.query((rs, _) -> new Highlight("highlight/ridden/" + rs.getLong("id"), rs.getString("name"), type(rs),
				rs.getDouble("lon"), rs.getDouble("lat"))).list();
	}

	private static @Nullable PoiType type(ResultSet rs) throws SQLException {
		String type = rs.getString("poi_type");
		return type == null ? null : PoiType.valueOf(type);
	}

	private static List<Long> pictures(ResultSet rs) throws SQLException {
		return List.of((Long[]) rs.getArray("pictures").getArray());
	}

	/** All of the user, sorted by name. */
	public List<OwnHighlight> findAll(long userId) {
		return jdbc.sql(OWN + " where h.user_id = :userId order by lower(h.name), h.id")
			.param("userId", userId).query((rs, _) -> own(rs)).list();
	}

	Optional<OwnHighlight> find(long userId, long id) {
		return jdbc.sql(OWN + " where h.user_id = :userId and h.id = :id")
			.param("userId", userId).param("id", id).query((rs, _) -> own(rs)).optional();
	}

	Optional<OwnHighlight> findShared(long userId, long id) {
		return jdbc.sql(OWN + " where h.id = :id and h.user_id is distinct from :userId and " + VISIBLE)
			.param("userId", userId).param("id", id).query((rs, _) -> own(rs)).optional();
	}

	/** Those of others that have been reported, or that nobody else can keep up to date. */
	List<ReportedHighlight> findReported(long adminId) {
		return jdbc.sql(OWN + """
				 where h.visibility = 'PUBLIC' and h.user_id is distinct from :adminId and h.archived_at is null
				  and (exists (select from highlight_report r where r.highlight_id = h.id) or h.user_id is null and h.problem is not null)
				order by lower(h.name), h.id""")
			.param("adminId", adminId)
			.query((rs, _) -> new ReportedHighlight(own(rs), rs.getString("creator"))).list();
	}

	/** Those of all users that are a place of OpenStreetMap. */
	List<OwnHighlight> findLinked() {
		return jdbc.sql(OWN + " where h.poi_id is not null and h.archived_at is null order by h.id")
			.query((rs, _) -> own(rs)).list();
	}

	private static OwnHighlight own(ResultSet rs) throws SQLException {
		String poiId = rs.getString("poi_id");
		String problem = rs.getString("problem");
		return new OwnHighlight(rs.getLong("id"), rs.getString("name"), rs.getString("description"), type(rs),
			rs.getDouble("lon"), rs.getDouble("lat"),
			poiId == null ? null : new LinkedPoi(poiId, rs.getString("poi_name"), rs.getDouble("poi_lon"), rs.getDouble("poi_lat")),
			problem == null ? null : Problem.valueOf(problem), rs.getObject("archived_at") != null, rs.getInt("tours"), pictures(rs),
			rs.getString("visibility").equals("PUBLIC"), texts(rs, "reports"), texts(rs, "answered_reports"));
	}

	private static List<String> texts(ResultSet rs, String column) throws SQLException {
		return List.of((String[]) rs.getArray(column).getArray());
	}

	long create(long userId, String name, @Nullable String description, @Nullable PoiType type, double lon, double lat,
				@Nullable LinkedPoi poi) {
		pois.lock(userId);
		// the key lets an exported file recognize it, unless another one is at the same position
		return jdbc.sql("""
				insert into highlight (user_id, name, description, poi_type, lon, lat, poi_id, poi_name, poi_lon, poi_lat, kept, import_key)
				values (:userId, :name, :description, :poiType, :lon, :lat, :poiId, :poiName, :poiLon, :poiLat, true,
				  case when exists (select from highlight where user_id = :userId and import_key = :key) then null else :key end)
				returning id""")
			.param("userId", userId)
			.param("name", name)
			.param("description", description, Types.VARCHAR)
			.param("poiType", nameOf(type), Types.VARCHAR)
			.param("lon", lon)
			.param("lat", lat)
			.param("poiId", poi == null ? null : poi.id(), Types.VARCHAR)
			.param("poiName", poi == null ? null : poi.name(), Types.VARCHAR)
			.param("poiLon", poi == null ? null : poi.lon(), Types.DOUBLE)
			.param("poiLat", poi == null ? null : poi.lat(), Types.DOUBLE)
			.param("key", keyOf(lon, lat), Types.VARCHAR)
			.query(Long.class).single();
	}

	void edit(long id, String name, @Nullable String description) {
		jdbc.sql("update highlight set name = :name, description = :description, kept = true where id = :id")
			.param("id", id).param("name", name).param("description", description, Types.VARCHAR).update();
	}

	void share(long id) {
		jdbc.sql("update highlight set visibility = 'PUBLIC', kept = true where id = :id").param("id", id).update();
	}

	@Transactional
	public void unshare(long id) {
		leaveToOthers(id);
		jdbc.sql("update highlight set visibility = 'PRIVATE' where id = :id").param("id", id).update();
		deleteReports(id);
	}

	/**
	 * The tours of others keep the name and position. Waypoints have them anyway, of highlights next to the route each of these
	 * users gets an own copy.
	 */
	private void leaveToOthers(long id) {
		Coordinate position = jdbc.sql("select lon, lat from highlight where id = :id").param("id", id)
			.query((rs, _) -> new Coordinate(rs.getDouble("lon"), rs.getDouble("lat"))).optional().orElse(null);
		if (position == null) {
			return;
		}
		String others = """
			from tour_highlight th join tour t on t.id = th.tour_id join highlight h on h.id = th.highlight_id
			where h.id = :id and t.user_id is distinct from h.user_id
			  and not t.waypoints @> jsonb_build_array(jsonb_build_object('poiId', 'highlight/' || h.id))
			""";
		String key = keyOf(position.lon(), position.lat());
		jdbc.sql("""
				insert into highlight (user_id, name, poi_type, lon, lat, archived_at, import_key)
				select distinct t.user_id, h.name, h.poi_type, h.lon, h.lat, h.archived_at, :key
				""" + others + "on conflict do nothing")
			.param("id", id).param("key", key).update();
		jdbc.sql("""
				insert into tour_highlight (tour_id, highlight_id)
				select used.id, copy.id from (select t.id, t.user_id
				""" + others + ") used join highlight copy on copy.user_id = used.user_id and copy.import_key = :key on conflict do nothing")
			.param("id", id).param("key", key).update();
		jdbc.sql("""
				delete from tour_highlight th using tour t, highlight h
				where t.id = th.tour_id and h.id = th.highlight_id and h.id = :id and t.user_id is distinct from h.user_id""")
			.param("id", id).update();
	}

	/** Another report of the same user takes the place of the first one. */
	void report(long userId, long id, String text) {
		jdbc.sql("""
				insert into highlight_report (highlight_id, user_id, text) values (:id, :userId, :text)
				on conflict (highlight_id, user_id) do update set text = excluded.text, answered = false, created_at = now()""")
			.param("id", id).param("userId", userId).param("text", text).update();
	}

	void answerReports(long id) {
		jdbc.sql("update highlight_report set answered = true where highlight_id = :id").param("id", id).update();
	}

	void deleteReports(long id) {
		jdbc.sql("delete from highlight_report where highlight_id = :id").param("id", id).update();
	}

	/** There is nothing left to check after that. */
	void move(long id, Coordinate position, @Nullable PoiType type, @Nullable LinkedPoi poi) {
		jdbc.sql("""
				update highlight set lon = :lon, lat = :lat, poi_type = :poiType, poi_id = :poiId, poi_name = :poiName,
				  poi_lon = :poiLon, poi_lat = :poiLat, problem = null, kept = true
				where id = :id""")
			.param("id", id)
			.param("lon", position.lon())
			.param("lat", position.lat())
			.param("poiType", nameOf(type), Types.VARCHAR)
			.param("poiId", poi == null ? null : poi.id(), Types.VARCHAR)
			.param("poiName", poi == null ? null : poi.name(), Types.VARCHAR)
			.param("poiLon", poi == null ? null : poi.lon(), Types.DOUBLE)
			.param("poiLat", poi == null ? null : poi.lat(), Types.DOUBLE)
			.update();
	}

	void setArchived(long id, boolean archived) {
		jdbc.sql("""
				update highlight set archived_at = case when :archived then now() end, problem = null, kept = true
				where id = :id""")
			.param("id", id).param("archived", archived).update();
	}

	/** The user may have changed the link in the meantime. */
	void setProblem(OwnHighlight highlight, Problem problem) {
		jdbc.sql("update highlight set problem = :problem where id = :id and poi_id = :poiId and archived_at is null")
			.param("id", highlight.id()).param("poiId", highlight.poi().id()).param("problem", problem.name()).update();
	}

	/** Takes over the place as it is now, with its position if the highlight follows it. */
	void follow(OwnHighlight highlight, LinkedPoi poi, boolean withPosition) {
		jdbc.sql("""
				update highlight set problem = null, poi_lon = :lon, poi_lat = :lat,
				  lon = case when :follows then :lon else lon end, lat = case when :follows then :lat else lat end
				where id = :id and poi_id = :poiId and lon = :oldLon and lat = :oldLat and archived_at is null""")
			.param("id", highlight.id())
			.param("poiId", poi.id())
			.param("lon", poi.lon())
			.param("lat", poi.lat())
			.param("oldLon", highlight.lon())
			.param("oldLat", highlight.lat())
			.param("follows", withPosition)
			.update();
	}

	/** Recordings keep their copy, and the tours of others the name and position. */
	@Transactional
	public void delete(long id) {
		leaveToOthers(id);
		jdbc.sql("delete from highlight where id = :id").param("id", id).update();
	}

	/**
	 * The highlights a planned tour contains, next to the route or as waypoints. Those that have been deleted in the meantime
	 * are left out.
	 */
	@Transactional
	public void setForTour(long userId, long tourId, Collection<String> ids) {
		pois.lock(userId);
		jdbc.sql("delete from tour_highlight where tour_id = (select id from tour where user_id = :userId and id = :tourId)")
			.param("userId", userId).param("tourId", tourId).update();
		jdbc.sql("""
				insert into tour_highlight (tour_id, highlight_id)
				select t.id, h.id from tour t, highlight h
				where t.user_id = :userId and t.id = :tourId and h.id = any (:ids) and\s""" + VISIBLE)
			.param("userId", userId).param("tourId", tourId)
			.param("ids", ids.stream().map(Highlight::parseId).toArray(Long[]::new)).update();
		deleteUnused(userId);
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
			.param("key", keyOf(highlight.lon(), highlight.lat()))
			.query(Long.class).single();
	}

	/** About one meter. */
	private static String keyOf(double lon, double lat) {
		return String.format(Locale.ROOT, "%.5f,%.5f", lon, lat);
	}

	private static @Nullable String nameOf(@Nullable PoiType type) {
		return type == null ? null : type.name();
	}

	/** Those without a tour or recording that came with an import. What the user has created or changed stays. */
	@Transactional
	public void deleteUnused(long userId) {
		pois.lock(userId);
		jdbc.sql("""
				delete from highlight h where user_id = :userId and not kept
				  and not exists (select from tour_highlight t where t.highlight_id = h.id)
				  and not exists (select from recording_highlight r where r.highlight_id = h.id)""")
			.param("userId", userId).update();
	}
}
