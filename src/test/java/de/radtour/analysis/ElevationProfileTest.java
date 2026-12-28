package de.radtour.analysis;

import de.radtour.geo.Coordinate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ElevationProfileTest {

	private static final double METERS_PER_DEGREE = 111_195;

	@Test
	void findsClimbsInTheOrderOfTheRoute() {
		ElevationProfile profile = profile(1000, 0, 1000, 50, 1000, -50, 1000, 0, 2000, 160, 500, 0);

		List<Climb> climbs = profile.climbs(500, 0.03);

		assertThat(climbs).hasSize(2);
		assertThat(climbs.getFirst().fromMeters()).isCloseTo(1000, within(75.0));
		assertThat(climbs.getFirst().length()).isCloseTo(1000, within(150.0));
		assertThat(climbs.getFirst().gradient()).isCloseTo(0.05, within(0.005));
		assertThat(climbs.getLast().ascent()).isCloseTo(160, within(5.0));
	}

	@Test
	void shortFlatPartDoesNotDivideAClimbButALongOneDoes() {
		assertThat(profile(1000, 60, 200, 0, 1000, 60).climbs(500, 0.03)).hasSize(1);
		assertThat(profile(1000, 60, 1000, 0, 1000, 60).climbs(500, 0.03)).hasSize(2);
	}

	@Test
	void ignoresWhatIsTooShortOrTooFlat() {
		ElevationProfile profile = profile(1000, 0, 400, 30, 1000, -30, 3000, 60);

		assertThat(profile.climbs(500, 0.03)).isEmpty();
		assertThat(profile.climbs(300, 0.03)).hasSize(1);
		assertThat(profile.climbs(500, 0.015)).hasSize(1);
	}

	@Test
	void findsSteepestPart() {
		Climb steepest = profile(2000, 60, 400, 40, 2000, 60).steepest().orElseThrow();

		assertThat(steepest.gradient()).isCloseTo(0.1, within(0.01));
		assertThat(steepest.fromMeters()).isCloseTo(2000, within(75.0));
		assertThat(steepest.length()).isCloseTo(400, within(100.0));
	}

	@Test
	void nothingWithoutElevation() {
		ElevationProfile profile = ElevationProfile.of(List.of(new Coordinate(8, 49, 100.0), new Coordinate(8, 49.1)));

		assertThat(profile.steepest()).isEmpty();
		assertThat(profile.climbs(500, 0.03)).isEmpty();
	}

	/** @param parts length of each part, followed by the meters it goes up */
	private static ElevationProfile profile(double... parts) {
		List<Coordinate> line = new ArrayList<>();
		double meters = 0;
		double elevation = 200;
		line.add(new Coordinate(8, 49, elevation));
		for (int i = 0; i < parts.length; i += 2) {
			meters += parts[i];
			elevation += parts[i + 1];
			line.add(new Coordinate(8, 49 + meters / METERS_PER_DEGREE, elevation));
		}
		return ElevationProfile.of(line);
	}
}
