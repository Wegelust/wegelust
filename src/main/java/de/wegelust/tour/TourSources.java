package de.wegelust.tour;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Remembers which planned tours of other services have already been here, also after they have been deleted. */
@Repository
public class TourSources {

	private final JdbcClient jdbc;

	TourSources(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Known> find(long userId, Source source, String id) {
		return jdbc.sql("""
				select external_id, tour_id, content_hash from tour_source
				where user_id = :userId and source = :source and external_id = :id""")
			.param("userId", userId).param("source", source.name()).param("id", id).query(Known.class).optional();
	}

	public List<Known> findAll(long userId, Source source) {
		return jdbc.sql("select external_id, tour_id, content_hash from tour_source where user_id = :userId and source = :source")
			.param("userId", userId).param("source", source.name()).query(Known.class).list();
	}

	/** @param hash of the line in the file */
	public void remember(long userId, Source source, String id, long tourId, String hash) {
		jdbc.sql("""
				insert into tour_source (user_id, source, external_id, tour_id, content_hash)
				values (:userId, :source, :id, (select id from tour where user_id = :userId and id = :tourId), :hash)
				on conflict (user_id, source, external_id) do update set tour_id = excluded.tour_id, content_hash = excluded.content_hash""")
			.param("userId", userId).param("source", source.name()).param("id", id).param("tourId", tourId).param("hash", hash)
			.update();
	}

	public enum Source {
		KOMOOT
	}

	/** @param tourId null if it has been deleted here */
	public record Known(String externalId, @Nullable Long tourId, String contentHash) {
	}
}
