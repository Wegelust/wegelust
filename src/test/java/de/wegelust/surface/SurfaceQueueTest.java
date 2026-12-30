package de.wegelust.surface;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.recording.NewRecording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.routing.RoutingException;
import de.wegelust.routing.RoutingProvider;
import de.wegelust.routing.Surface;
import de.wegelust.routing.SurfaceSection;
import de.wegelust.routing.Trail;
import de.wegelust.tour.TourRepository;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SurfaceQueueTest {

	@Autowired
	private SurfaceQueue queue;
	@Autowired
	private SurfaceRepository repository;
	@Autowired
	private TourRepository tours;
	@Autowired
	private RecordingRepository recordings;
	@Autowired
	private UserRepository users;
	@Autowired
	private JdbcClient jdbc;
	@MockitoBean
	private RoutingProvider routing;

	private long anna;
	private long ben;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording restart identity cascade").update();
		anna = users.insert("anna", "-", Role.USER);
		ben = users.insert("ben", "-", Role.USER);
	}

	@Test
	void findsSurfacesOfToursAndRides() throws Exception {
		routesAreMadeOf(Surface.SAND);
		long tour = tour(anna, 8);
		long ride = ride(ben, 9);

		queue.findAll();

		assertThat(tours.findById(anna, tour).orElseThrow().surfaces()).extracting(SurfaceSection::surface).containsExactly(Surface.SAND);
		assertThat(recordings.findById(ben, ride).orElseThrow().surfaces()).extracting(SurfaceSection::surface).containsExactly(Surface.SAND);
		clearInvocations(routing);
		queue.findAll();
		verifyNoInteractions(routing);
	}

	@Test
	void keepsWhatIsMissingWhileBRouterDoesNotAnswer() {
		when(routing.route(any(), any(), any())).thenThrow(RoutingException.unavailable("Nicht erreichbar", null));
		long tour = tour(anna, 8);

		assertThatThrownBy(() -> queue.findAll()).isInstanceOf(RoutingException.class);

		assertThat(tours.findById(anna, tour).orElseThrow().surfaces()).isNull();
	}

	@Test
	void oneBrokenLineDoesNotStopTheOthers() throws Exception {
		when(routing.route(any(), any(), any())).thenAnswer(call -> {
			Coordinate from = call.getArgument(0);
			if (from.lon() > 8.5) {
				throw new IllegalStateException("Broken");
			}
			return leg(from, call.getArgument(1), Surface.GRASS);
		});
		long good = tour(anna, 8);
		long broken = tour(anna, 9);

		queue.findAll();

		assertThat(tours.findById(anna, good).orElseThrow().surfaces()).hasSize(1);
		assertThat(tours.findById(anna, broken).orElseThrow().surfaces()).isEmpty();
	}

	@Test
	void usersTakeTurnsAndTheNewestLineComesFirst() {
		tour(anna, 8);
		long newest = tour(anna, 9);
		long other = ride(ben, 8);

		SurfaceRepository.PendingLine first = repository.findNext(0).orElseThrow();
		SurfaceRepository.PendingLine second = repository.findNext(first.userId()).orElseThrow();
		SurfaceRepository.PendingLine third = repository.findNext(second.userId()).orElseThrow();

		assertThat(first.id()).isEqualTo(newest);
		assertThat(second.userId()).isEqualTo(ben);
		assertThat(second.id()).isEqualTo(other);
		assertThat(third.userId()).isEqualTo(anna);
	}

	@Test
	void doesNotSaveSurfacesOfAReplacedLine() {
		long tour = tour(anna, 8);
		SurfaceRepository.PendingLine line = repository.findNext(0).orElseThrow();
		List<Coordinate> changed = line(8.1);
		tours.replaceImported(anna, tour, changed, Geo.length(changed), 0, "changed");

		repository.save(line, List.of(new SurfaceSection(Surface.SAND, 0, 100)));

		assertThat(tours.findById(anna, tour).orElseThrow().surfaces()).isNull();
	}

	@Test
	void replacedLineNeedsNewSurfaces() throws Exception {
		routesAreMadeOf(Surface.SAND);
		long tour = tour(anna, 8);
		long ride = ride(anna, 8);
		queue.findAll();

		List<Coordinate> changed = line(8.1);
		tours.replaceImported(anna, tour, changed, Geo.length(changed), 0, "changed");
		recordings.replace(anna, ride, recording(8.1));

		assertThat(tours.findById(anna, tour).orElseThrow().surfaces()).isNull();
		assertThat(recordings.findById(anna, ride).orElseThrow().surfaces()).isNull();
	}

	@Test
	void otherBikeMayNeedNewSurfaces() throws Exception {
		routesAreMadeOf(Surface.SAND);
		long ride = ride(anna, 8);
		repository.findNext(0).ifPresent(line -> repository.save(line, List.of(new SurfaceSection(Surface.SAND, Trail.S2, 0, 100))));

		recordings.changeBike(anna, ride, Bike.TOURING);
		assertThat(recordings.findById(anna, ride).orElseThrow().surfaces()).extracting(SurfaceSection::trail).containsExactly(Trail.S2);

		recordings.changeBike(anna, ride, Bike.MTB);
		assertThat(recordings.findById(anna, ride).orElseThrow().surfaces()).isNull();
	}

	private void routesAreMadeOf(Surface surface) {
		when(routing.route(any(), any(), any())).thenAnswer(call -> leg(call.getArgument(0), call.getArgument(1), surface));
	}

	private static RoutingProvider.Leg leg(Coordinate from, Coordinate to, Surface surface) {
		return new RoutingProvider.Leg(List.of(from, to), 0, List.of(new SurfaceSection(surface, 0, Geo.distance(from, to))));
	}

	private long tour(long user, double lon) {
		List<Coordinate> line = line(lon);
		return tours.insertImported(user, "Tour", Bike.ROAD, List.of(), line, Geo.length(line), 0, "hash" + lon).orElseThrow();
	}

	private long ride(long user, double lon) {
		return recordings.insert(user, recording(lon)).orElseThrow();
	}

	private static NewRecording recording(double lon) {
		List<Coordinate> line = line(lon);
		return new NewRecording("Fahrt", Bike.ROAD, null, line, List.of(), Geo.length(line), 0, null, null, null, "hash" + lon);
	}

	private static List<Coordinate> line(double lon) {
		return List.of(new Coordinate(lon, 49), new Coordinate(lon, 49.01), new Coordinate(lon, 49.02));
	}
}
