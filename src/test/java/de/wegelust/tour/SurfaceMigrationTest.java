package de.wegelust.tour;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.routing.Bike;
import de.wegelust.routing.BikeProfile;
import de.wegelust.routing.Route;
import de.wegelust.routing.RouteMode;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Waypoint;
import de.wegelust.user.Role;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SurfaceMigrationTest {

	private static final Coordinate START = new Coordinate(8, 49);
	private static final Coordinate MIDDLE = new Coordinate(8, 49.01);
	private static final Coordinate END = new Coordinate(8, 49.02);
	private static final double HALF = Geo.distance(START, MIDDLE);
	private static final double LENGTH = Geo.length(List.of(START, MIDDLE, END));

	@Autowired
	private SurfaceMigration migration;
	@Autowired
	private TourRepository tours;
	@Autowired
	private UserRepository users;
	@Autowired
	private JdbcClient jdbc;
	@MockitoBean
	private RoutingProvider routing;

	private long user;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording restart identity cascade").update();
		user = users.insert("anna", "-", Role.USER);
	}

	@Test
	void addsSurfacesToPlannedToursOnly() throws Exception {
		when(routing.route(any(), any(), any())).thenReturn(new RoutingProvider.Leg(List.of(START, MIDDLE, END), 0,
			List.of(new SurfaceSection(Surface.ASPHALT, 0, HALF), new SurfaceSection(Surface.SAND, HALF, LENGTH))));
		long planned = insert(List.of(START, MIDDLE, END));
		long imported = tours.insertImported(user, "Import", Bike.ROAD, List.of(), List.of(START, END), LENGTH, 0, "hash").orElseThrow();
		Object before = updatedAt(planned);

		migration.migrate();

		assertThat(tours.findById(user, planned).orElseThrow().surfaces()).extracting(SurfaceSection::surface)
			.containsExactly(Surface.ASPHALT, Surface.SAND);
		assertThat(updatedAt(planned)).isEqualTo(before);
		assertThat(tours.findById(user, imported).orElseThrow().surfaces()).isNull();

		clearInvocations(routing);
		migration.migrate();
		verifyNoInteractions(routing);
	}

	@Test
	void surfaceIsUnknownWhereTheRouteIsDifferentNow() {
		Coordinate detour = new Coordinate(8.01, 49.005);
		List<Coordinate> now = List.of(START, detour, MIDDLE, END);
		double length = Geo.length(now);
		Route route = new Route(now, length, 0, List.of(), List.of(), List.of(new SurfaceSection(Surface.GRASS, 0, length)));

		assertThat(SurfaceMigration.transfer(route, List.of(START, MIDDLE, END))).containsExactly(
			new SurfaceSection(Surface.UNKNOWN, 0, HALF), new SurfaceSection(Surface.GRASS, HALF, LENGTH));
	}

	@Test
	void continuesAfterATourWithoutRoute() throws Exception {
		long first = insert(List.of(START, MIDDLE, END));
		long second = insert(List.of(START, MIDDLE, END));
		when(routing.route(any(), any(), any())).thenThrow(RoutingException.noRoute("Kein Weg"))
			.thenReturn(new RoutingProvider.Leg(List.of(START, MIDDLE, END), 0, List.of(new SurfaceSection(Surface.SAND, 0, LENGTH))));

		migration.migrate();

		assertThat(tours.findById(user, first).orElseThrow().surfaces()).isEmpty();
		assertThat(tours.findById(user, second).orElseThrow().surfaces()).hasSize(1);
	}

	/** As it was before the surfaces were stored. */
	private long insert(List<Coordinate> line) {
		long id = tours.insert(user, new PlannedTour("Tour", RouteMode.A_TO_B, BikeProfile.GRAVEL_FAST,
			List.of(new Waypoint(8, 49, null, null), new Waypoint(8, 49.02, null, null)), List.of(), List.of(), null, null,
			new Route(line, LENGTH, 0, List.of(0.0, LENGTH), List.of(0.0), List.of())));
		jdbc.sql("update tour set surfaces = null where id = :id").param("id", id).update();
		return id;
	}

	private Object updatedAt(long id) {
		return jdbc.sql("select updated_at from tour where id = :id").param("id", id).query().singleValue();
	}
}
