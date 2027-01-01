package de.wegelust.importing;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.Coordinate;
import de.wegelust.importing.ImportService.ImportResult;
import de.wegelust.importing.ImportService.ImportType;
import de.wegelust.poi.PoiType;
import de.wegelust.poi.RememberedPoi;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.Waypoint;
import de.wegelust.tour.PlannedTour;
import de.wegelust.tour.TourRepository;
import de.wegelust.user.Role;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ImportLimitsTest {

	private static final Route ROUTE = new Route(List.of(new Coordinate(8, 49), new Coordinate(8, 49.1)), 1, 0, List.of(0.0, 1.0), List.of(0.0), List.of());

	@Autowired
	private ImportService service;
	@Autowired
	private TourRepository tours;
	@Autowired
	private UserRepository users;
	@Autowired
	private JdbcClient jdbc;

	private long anna;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording cascade").update();
		anna = users.insert("anna", "", Role.USER);
	}

	private ImportResult importTrack(String name, String points) {
		String gpx = "<gpx><trk><name>" + name + "</name><trkseg>" + points + "</trkseg></trk></gpx>";
		byte[] content = gpx.getBytes(StandardCharsets.UTF_8);
		return service.importFiles(anna, List.of(
			new Upload("a.gpx", content.length, new ByteArrayResource(content), ImportType.PLANNED, Bike.ROAD)), null);
	}

	/** Lines are divided into short steps to compare them, which would need all of the memory. */
	@Test
	void rejectsEndlessTracks() {
		String points = IntStream.range(0, 12_000).mapToObj(i -> "<trkpt lat=\"" + (i % 2 == 0 ? 49 : 49.008) + "\" lon=\"8\"/>")
			.collect(Collectors.joining());
		assertThat(importTrack("Endlos", points).failed()).containsExactly("a.gpx");
		assertThat(tours.findAll(anna)).isEmpty();
	}

	@Test
	void shortensNames() {
		importTrack("x".repeat(10_000), "<trkpt lat=\"49\" lon=\"8\"/><trkpt lat=\"49.1\" lon=\"8\"/>");
		assertThat(tours.findAll(anna).getFirst().name()).hasSize(200);
	}

	private static RememberedPoi place(String id) {
		return new RememberedPoi(id, PoiType.HOTEL, id, null, null, false, false, 8, 49);
	}

	private long tour(List<RememberedPoi> remembered, RememberedPoi night) {
		return tours.insert(anna, new PlannedTour("Tour", RouteMode.A_TO_B, BikeProfile.ROAD_QUIET,
			List.of(new Waypoint(8, 49, null, null), new Waypoint(8, 49.1, null, night.id())), remembered, List.of(night), null, null, ROUTE));
	}

	@Test
	void placesDisappearWithTheLastTour() {
		long first = tour(List.of(place("a"), place("b")), place("night"));
		long second = tour(List.of(place("b")), place("other night"));
		users.insert("ben", "", Role.USER);

		tours.delete(anna, first);
		assertThat(places()).containsExactlyInAnyOrder("b", "other night");

		tours.update(anna, second, new PlannedTour("Tour", RouteMode.A_TO_B, BikeProfile.ROAD_QUIET,
			List.of(new Waypoint(8, 49, null, null), new Waypoint(8, 49.1, null, null)), List.of(place("c")), List.of(), null, null, ROUTE));
		assertThat(places()).containsExactly("c");
	}

	private List<String> places() {
		return jdbc.sql("select id from poi").query(String.class).list();
	}
}
