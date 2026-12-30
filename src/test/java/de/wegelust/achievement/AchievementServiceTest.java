package de.wegelust.achievement;

import de.wegelust.achievement.Achievements.Best;
import de.wegelust.achievement.Achievements.Kind;
import de.wegelust.achievement.Achievements.Mountain;
import de.wegelust.geo.Coordinate;
import de.wegelust.geo.Geo;
import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class AchievementServiceTest {

	private static final double METERS_PER_DEGREE = 111_195;

	@Test
	void showsTheBestRidesFromTheHighestToTheLowest() {
		List<Mountain> mountains = mountains(Map.of(
			1L, line(20_000, 100, 200),
			2L, line(5_000, 300, 800),
			3L, line(1_000, 100, 220)), List.of());

		assertThat(mountains).extracting(Mountain::id).containsExactly(2L, 3L, 1L);
		assertThat(kinds(mountains.get(0))).containsExactly(Kind.HIGHEST, Kind.MOST_ASCENT, Kind.LARGEST_CLIMB, Kind.HARDEST);
		assertThat(kinds(mountains.get(1))).containsExactly(Kind.STEEPEST);
		assertThat(mountains.get(1).best().getFirst().value()).isCloseTo(0.12, within(0.01));
		assertThat(kinds(mountains.get(2))).containsExactly(Kind.LONGEST);
	}

	@Test
	void impossibleGradientIsAnErrorOfTheElevations() {
		List<Mountain> mountains = mountains(Map.of(1L, line(1_000, 100, 500), 2L, line(2_000, 100, 200)), List.of());

		assertThat(mountains).filteredOn(mountain -> kinds(mountain).contains(Kind.STEEPEST)).extracting(Mountain::id).containsExactly(2L);
	}

	@Test
	void completesThePictureWithOtherWaysOnly() {
		Map<Long, List<Coordinate>> lines = new LinkedHashMap<>();
		LongStream.rangeClosed(1, 8).forEach(id -> lines.put(id, line(5_000 + id, 100, 200 + id)));

		List<Mountain> mountains = mountains(lines, List.of(List.of(7L, 8L)));

		assertThat(mountains).extracting(Mountain::id).doesNotContain(7L).hasSize(5);
		assertThat(mountains.getFirst().times()).isEqualTo(2);
		assertThat(mountains.getLast().best()).isEmpty();
	}

	@Test
	void ridesWithoutElevationsAreNoMountains() {
		assertThat(mountains(Map.of(1L, List.of(new Coordinate(8, 49), new Coordinate(8, 49.1))), List.of())).isEmpty();
	}

	@Test
	void eachWayIsNewOnlyOnce() {
		List<Coordinate> there = line(5_000, 100, 200);
		List<Coordinate> andBack = new ArrayList<>(there);
		andBack.addAll(there.reversed());

		Map<Long, List<Coordinate>> lines = new LinkedHashMap<>();
		lines.put(1L, andBack);
		lines.put(2L, there);
		lines.put(3L, line(8_000, 100, 200));
		Map<Long, Double> meters = AchievementService.newMeters(lines);

		assertThat(meters.get(1L)).isCloseTo(5_000, within(200.0));
		assertThat(meters.get(2L)).isCloseTo(0, within(200.0));
		assertThat(meters.get(3L)).isCloseTo(3_000, within(200.0));
	}

	private static List<Kind> kinds(Mountain mountain) {
		return mountain.best().stream().map(Best::kind).toList();
	}

	private static List<Mountain> mountains(Map<Long, List<Coordinate>> lines, List<List<Long>> ways) {
		Map<Long, RideAnalysis> analyses = new LinkedHashMap<>();
		List<RecordingSummary> rides = new ArrayList<>();
		lines.forEach((id, line) -> {
			RideAnalysis.of(line, Geo.length(line)).ifPresent(analysis -> analyses.put(id, analysis));
			rides.add(new RecordingSummary(id, "Fahrt " + id, Bike.ROAD, null, Geo.length(line), Geo.ascent(line), null));
		});
		return AchievementService.mountains(rides, analyses, ways);
	}

	/** To the north, evenly uphill. */
	private static List<Coordinate> line(double meters, double from, double to) {
		return LongStream.rangeClosed(0, 100).mapToObj(i ->
			new Coordinate(8, 49 + i / 100.0 * meters / METERS_PER_DEGREE, from + i / 100.0 * (to - from))).toList();
	}
}
