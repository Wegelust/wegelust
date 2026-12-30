package de.wegelust.geo;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.tour.TourRepository;
import de.wegelust.user.Role;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ExistingLinesTest {

	private static final Coordinate START = new Coordinate(8, 49, 100.0);
	private static final Coordinate MIDDLE = new Coordinate(8, 49.001, 110.0);
	private static final Coordinate END = new Coordinate(8, 49.002, 120.0);
	private static final List<Coordinate> SIMPLIFIED = List.of(new Coordinate(8, 49), new Coordinate(8, 49.002));

	@Autowired
	private ExistingLines existingLines;
	@Autowired
	private TourRepository tours;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private CoordinateJson coordinateJson;
	@Autowired
	private UserRepository users;
	@Autowired
	private JdbcClient jdbc;

	@Test
	void simplifiesOnlyLinesFromBefore() {
		jdbc.sql("truncate app_user, tour, recording cascade").update();
		long anna = users.insert("anna", "", Role.USER);
		List<Coordinate> line = List.of(START, MIDDLE, END);
		long before = tours.insertImported(anna, "Vorher", Bike.ROAD, List.of(), line, 222, 20, "a").orElseThrow();
		long after = tours.insertImported(anna, "Nachher", Bike.ROAD, List.of(), line, 222, 20, "b").orElseThrow();
		List<Coordinate> kept = List.of(new Coordinate(9, 50), new Coordinate(9, 51));
		jdbc.sql("update tour set simplified = null where id = :id").param("id", before).update();
		jdbc.sql("update tour set simplified = :line::jsonb where id = :id").param("id", after)
			.param("line", coordinateJson.write(kept)).update();
		long ride = jdbc.sql("""
				insert into recording (user_id, name, bike, coordinates, distance_meters, ascent_meters, content_hash)
				values (:userId, 'Fahrt', 'ROAD', :line::jsonb, 222, 20, 'c') returning id""")
			.param("userId", anna).param("line", coordinateJson.write(line)).query(Long.class).single();

		existingLines.simplify();

		assertThat(tours.findAllSimplified(anna)).containsEntry(before, SIMPLIFIED).containsEntry(after, kept);
		assertThat(recordings.findAllSimplified(anna)).containsEntry(ride, SIMPLIFIED);
	}
}
