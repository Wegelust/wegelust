package de.wegelust.importing;

import de.wegelust.fit.FitBodyData;
import de.wegelust.gpx.GpxBodyData;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/** Files that were imported before this version still contain data about the body of the rider, such as the heart rate. */
@Component
class V37__Remove_body_data extends BaseJavaMigration {

	private static final Logger LOG = LoggerFactory.getLogger(V37__Remove_body_data.class);

	@Override
	public void migrate(Context context) throws SQLException {
		clean(context.getConnection(), "gpx", GpxBodyData::remove);
		clean(context.getConnection(), "fit", FitBodyData::remove);
	}

	/** One file after the other, all of them together may not fit into the memory. */
	private static void clean(Connection connection, String column, UnaryOperator<byte[]> remove) throws SQLException {
		List<Long> ids = new ArrayList<>();
		try (Statement statement = connection.createStatement();
			 ResultSet rows = statement.executeQuery("select id from recording where " + column + " is not null order by id")) {
			while (rows.next()) {
				ids.add(rows.getLong(1));
			}
		}
		int changed = 0;
		try (PreparedStatement select = connection.prepareStatement("select " + column + " from recording where id = ?");
			 PreparedStatement update = connection.prepareStatement("update recording set " + column + " = ? where id = ?")) {
			for (long id : ids) {
				select.setLong(1, id);
				byte[] file;
				try (ResultSet row = select.executeQuery()) {
					row.next();
					file = row.getBytes(1);
				}
				byte[] cleaned;
				try {
					cleaned = remove.apply(file);
				} catch (RuntimeException e) {
					// It was readable when it was imported, so this should not happen. Nobody loses a file because of it.
					LOG.warn("Could not remove the body data from the {} file of recording {}", column, id, e);
					continue;
				}
				if (cleaned != file) {
					update.setBytes(1, cleaned);
					update.setLong(2, id);
					update.executeUpdate();
					changed++;
				}
			}
		}
		LOG.info("Removed body data from {} of {} {} files", changed, ids.size(), column);
	}
}
