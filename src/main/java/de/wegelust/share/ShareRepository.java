package de.wegelust.share;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

@Repository
public class ShareRepository {

	private static final String COLUMNS = """
		share.token, share.user_id, share.tour_id, share.recording_id, share.show_start, share.show_end, share.show_pictures, share.created_at""";

	private final JdbcClient jdbc;
	private final SecureRandom random = new SecureRandom();

	ShareRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** For everybody who knows the link. Those of locked users do not work. */
	public Optional<Share> findByToken(String token) {
		return jdbc.sql("select " + COLUMNS + " from share join app_user on app_user.id = share.user_id where token = :token and not locked")
			.param("token", token).query(Share.class).optional();
	}

	public Optional<Share> find(long userId, Share.Target target) {
		return jdbc.sql("select %s from share where user_id = :userId and %s = :id".formatted(COLUMNS, target.column()))
			.param("userId", userId).param("id", target.id()).query(Share.class).optional();
	}

	/** Tours and rides, those that were shared last come first. */
	public List<SharedTour> findAll(long userId) {
		return jdbc.sql("""
				select token, tour_id, recording_id, coalesce(tour.name, recording.name) as name,
				  coalesce(tour.distance_meters, recording.distance_meters) as distance_meters, show_pictures, share.created_at
				from share left join tour on tour.id = tour_id left join recording on recording.id = recording_id
				where share.user_id = :userId order by share.created_at desc, token""")
			.param("userId", userId)
			.query((row, _) -> {
				long tour = row.getLong("tour_id");
				Share.Target target = row.wasNull() ? Share.Target.recording(row.getLong("recording_id")) : Share.Target.tour(tour);
				return new SharedTour(target, Share.path(row.getString("token")), row.getString("name"), row.getDouble("distance_meters"),
					row.getBoolean("show_pictures"), row.getTimestamp("created_at").toInstant());
			})
			.list();
	}

	public boolean existsAny(long userId) {
		return jdbc.sql("select exists (select from share where user_id = :userId)").param("userId", userId).query(Boolean.class).single();
	}

	/** Creates the link, or changes what the existing one shows. The target has to belong to the user. */
	public void save(long userId, Share.Target target, Share.Options options) {
		byte[] token = new byte[16];
		random.nextBytes(token);
		jdbc.sql("""
				insert into share (token, user_id, %1$s, show_start, show_end, show_pictures)
				values (:token, :userId, :id, :showStart, :showEnd, :showPictures)
				on conflict (%1$s) do update set show_start = excluded.show_start, show_end = excluded.show_end,
				  show_pictures = excluded.show_pictures""".formatted(target.column()))
			.param("token", Base64.getUrlEncoder().withoutPadding().encodeToString(token))
			.param("userId", userId)
			.param("id", target.id())
			.param("showStart", options.showStart())
			.param("showEnd", options.showEnd())
			.param("showPictures", options.showPictures())
			.update();
	}

	/** The link never works again, a new one is different. */
	public void delete(long userId, Share.Target target) {
		jdbc.sql("delete from share where user_id = :userId and %s = :id".formatted(target.column()))
			.param("userId", userId).param("id", target.id()).update();
	}
}
