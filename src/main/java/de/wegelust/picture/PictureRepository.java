package de.wegelust.picture;

import de.wegelust.geo.Coordinate;
import de.wegelust.highlight.HighlightRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
class PictureRepository {

	private final JdbcClient jdbc;

	PictureRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	List<Picture> find(long userId, PictureOwner owner) {
		return jdbc.sql("""
				select id, width, height, title, lon, lat, taken_at from picture
				where user_id = :userId and %s = :owner and content is not null order by id""".formatted(owner.column()))
			.param("userId", userId).param("owner", owner.id())
			.query((rs, _) -> {
				OffsetDateTime takenAt = rs.getObject("taken_at", OffsetDateTime.class);
				return new Picture(rs.getLong("id"), rs.getInt("width"), rs.getInt("height"), rs.getString("title"),
					rs.getObject("lon", Double.class), rs.getObject("lat", Double.class), takenAt == null ? null : takenAt.toInstant());
			}).list();
	}

	/** Of the uploaded files, also of those whose picture has been deleted. */
	Set<String> findHashes(long userId, PictureOwner owner) {
		return new HashSet<>(jdbc.sql("select content_hash from picture where user_id = :userId and %s = :owner".formatted(owner.column()))
			.param("userId", userId).param("owner", owner.id()).query(String.class).list());
	}

	/** Also pictures of highlights that others have shared. */
	Optional<byte[]> findContent(long userId, long id, boolean thumbnail) {
		return jdbc.sql("select " + (thumbnail ? "p.thumbnail" : "p.content") + " from picture p left join highlight h on h.id = p.highlight_id where p.id = :id and p.content is not null and (p.user_id = :userId or "
				+ HighlightRepository.VISIBLE + ")")
			.param("userId", userId).param("id", id)
			.query((rs, _) -> rs.getBytes(1)).optional();
	}

	/** Brings back a picture that has been deleted. Does nothing if it is already there. */
	void insert(long userId, PictureOwner owner, PictureService.Source source, String hash, PhotoFile photo, @Nullable Instant takenAt) {
		Coordinate position = photo.position();
		jdbc.sql("""
				insert into picture (user_id, %1$s, source, content_hash, content, thumbnail, width, height, title, lon, lat, taken_at)
				values (:userId, :owner, :source, :hash, :content, :thumbnail, :width, :height, :title, :lon, :lat, :takenAt)
				on conflict (%1$s, content_hash) do update set content = excluded.content, thumbnail = excluded.thumbnail,
				  source = excluded.source
				where picture.content is null""".formatted(owner.column()))
			.param("userId", userId)
			.param("owner", owner.id())
			.param("source", source.name())
			.param("hash", hash)
			.param("content", photo.content())
			.param("thumbnail", photo.thumbnail())
			.param("width", photo.width())
			.param("height", photo.height())
			.param("title", photo.title(), Types.VARCHAR)
			.param("lon", position == null ? null : position.lon(), Types.DOUBLE)
			.param("lat", position == null ? null : position.lat(), Types.DOUBLE)
			.param("takenAt", takenAt == null ? null : takenAt.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
			.update();
	}

	/** @return what it belonged to */
	Optional<PictureOwner> delete(long userId, long id) {
		Optional<PictureOwner> owner = jdbc.sql("""
				update picture set content = null, thumbnail = null, title = null, lon = null, lat = null, taken_at = null
				where user_id = :userId and id = :id and content is not null returning tour_id, recording_id, highlight_id""")
			.param("userId", userId).param("id", id)
			.query((rs, _) -> {
				for (PictureOwner.Kind kind : PictureOwner.Kind.values()) {
					Long owned = rs.getObject(new PictureOwner(kind, 0).column(), Long.class);
					if (owned != null) {
						return new PictureOwner(kind, owned);
					}
				}
				throw new IllegalStateException("The picture belongs to nothing");
			}).optional();
		// only another import could bring it back
		jdbc.sql("delete from picture where user_id = :userId and id = :id and source <> 'KOMOOT'")
			.param("userId", userId).param("id", id).update();
		return owner;
	}
}
