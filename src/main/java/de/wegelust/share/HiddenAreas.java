package de.wegelust.share;

import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.util.List;
import java.util.Optional;

/**
 * Each place of a user keeps its area for all links, now and later. If every link had its own, the place would be where they
 * overlap. Only the areas are stored, not the places.
 */
@Repository
public class HiddenAreas {

	private final JdbcClient jdbc;
	private final TransactionTemplate transaction;
	private final SecureRandom random = new SecureRandom();

	HiddenAreas(JdbcClient jdbc, TransactionTemplate transaction) {
		this.jdbc = jdbc;
		this.transaction = transaction;
	}

	/** What others may see of a line of this user. Empty if hardly anything would be left. */
	public Optional<VisibleLine> cut(long userId, List<Coordinate> line, Share.Options options) {
		if (line.size() < 2) {
			return Optional.empty();
		}
		return VisibleLine.of(line, options.showStart() ? null : around(userId, line.getFirst()),
			options.showEnd() ? null : around(userId, line.getLast()));
	}

	private HiddenArea around(long userId, Coordinate place) {
		HiddenArea known = find(userId, place);
		return known != null ? known : transaction.execute(_ -> {
			// only one of several requests at the same time may create it
			jdbc.sql("select id from app_user where id = :userId for update").param("userId", userId).query(Long.class).optional();
			HiddenArea created = find(userId, place);
			return created != null ? created : create(userId, place);
		});
	}

	private @Nullable HiddenArea find(long userId, Coordinate place) {
		return jdbc.sql("select lon, lat from hidden_area where user_id = :userId order by id").param("userId", userId)
			.query((row, _) -> new HiddenArea(new Coordinate(row.getDouble("lon"), row.getDouble("lat")))).list().stream()
			.filter(area -> area.hides(place)).findFirst().orElse(null);
	}

	private HiddenArea create(long userId, Coordinate place) {
		// the root makes all positions equally likely, otherwise most would be close to the place
		Coordinate center = Geo.move(place, HiddenArea.MAX_SHIFT_METERS * Math.sqrt(random.nextDouble()), random.nextDouble(2 * Math.PI));
		jdbc.sql("insert into hidden_area (user_id, lon, lat) values (:userId, :lon, :lat)")
			.param("userId", userId).param("lon", center.lon()).param("lat", center.lat()).update();
		return new HiddenArea(center);
	}
}
