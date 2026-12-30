package de.wegelust.achievement;

import de.wegelust.TestcontainersConfiguration;
import de.wegelust.achievement.Achievements.Mountain;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.recording.NewRecording;
import de.wegelust.recording.RecordingRepository;
import de.wegelust.routing.Bike;
import de.wegelust.user.Role;
import de.wegelust.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AchievementUpdatesTest {

	@Autowired
	private AchievementUpdates updates;
	@Autowired
	private AchievementService achievements;
	@Autowired
	private AchievementRepository repository;
	@MockitoSpyBean
	private RecordingRepository recordings;
	@Autowired
	private UserRepository users;
	@Autowired
	private JdbcClient jdbc;

	private long anna;
	private long ben;

	@BeforeEach
	void setUp() {
		jdbc.sql("truncate app_user, tour, recording restart identity cascade").update();
		anna = users.insert("anna", "-", Role.USER);
		ben = users.insert("ben", "-", Role.USER);
	}

	@Test
	void calculatesForAllWhoseRidesHaveChanged() {
		long first = ride(anna, 8);
		ride(ben, 9);
		assertThat(achievements.findKnown(anna)).isEmpty();

		updates.updateAll();

		assertThat(repository.findOutdated()).isEmpty();
		assertThat(mountains(anna)).extracting(Mountain::id).containsExactly(first);

		long second = ride(anna, 10);

		assertThat(repository.findOutdated()).containsExactly(anna);
		assertThat(achievements.findKnown(anna).orElseThrow().outdated()).isTrue();
		assertThat(mountains(anna)).extracting(Mountain::id).containsExactly(first);

		updates.updateAll();

		assertThat(achievements.findKnown(anna).orElseThrow().outdated()).isFalse();
		assertThat(mountains(anna)).extracting(Mountain::id).containsExactlyInAnyOrder(first, second);
	}

	@Test
	void readsNoLinesUnlessRidesHaveChanged() {
		long ride = ride(anna, 8);
		Achievements calculated = achievements.find(anna);
		clearInvocations(recordings);

		assertThat(achievements.find(anna)).isEqualTo(calculated);
		recordings.rename(anna, ride, "Hausrunde");
		recordings.changeBike(anna, ride, Bike.MTB);

		assertThat(repository.findOutdated()).isEmpty();
		assertThat(achievements.findKnown(anna).orElseThrow().outdated()).isFalse();
		assertThat(mountains(anna)).extracting(Mountain::name).containsExactly("Hausrunde");
		verify(recordings, never()).findAllCoordinates(anyLong());
	}

	@Test
	void deletedRideIsGoneAtOnce() {
		long ride = ride(anna, 8);
		updates.updateAll();

		recordings.delete(anna, ride);

		assertThat(mountains(anna)).isEmpty();
		assertThat(achievements.findKnown(anna).orElseThrow().outdated()).isTrue();
		assertThat(achievements.find(anna).waysMeters()).isZero();
	}

	private List<Mountain> mountains(long userId) {
		return achievements.findKnown(userId).orElseThrow().achievements().mountains();
	}

	private long ride(long user, double lon) {
		List<Coordinate> line = List.of(new Coordinate(lon, 49, 100.0), new Coordinate(lon, 49.01, 140.0), new Coordinate(lon, 49.02, 110.0));
		return recordings.insert(user, new NewRecording("Fahrt", Bike.ROAD, null, line, List.of(), Geo.length(line), 40, null, null, null,
			"hash" + lon)).orElseThrow();
	}
}
