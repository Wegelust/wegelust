package de.wegelust.achievement;

import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;

class RiderTitleTest {

	private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-06-01T12:00:00Z");

	@Test
	void tellsWhatSomebodyLikes() {
		assertThat(title(rides(0, 10, Bike.ROAD, 500, 1), 10_000))
			.isEqualTo(new RiderTitle("Bergverliebte Asphaltseele", "Du und dein Rennrad: ein Jahr voller Berge."));
		assertThat(title(rides(0, 10, Bike.GRAVEL, 250, 1), 40_000).name()).isEqualTo("Neugierige Schotterseele");
		assertThat(title(rides(0, 10, Bike.TOURING, 50, 1), 20_000).name()).isEqualTo("Windverliebte Reiseseele");
		assertThat(title(rides(0, 10, Bike.MTB, 250, 1), 5_000).name()).isEqualTo("Heimatverliebte Waldseele");
	}

	@Test
	void severalBikesAreAtHomeEverywhere() {
		List<RecordingSummary> rides = Stream.concat(rides(0, 6, Bike.ROAD, 250, 1).stream(), rides(6, 6, Bike.GRAVEL, 250, 1).stream()).toList();

		assertThat(title(rides, 20_000)).isEqualTo(new RiderTitle("Vergnügte Wegeseele", "Du und deine Räder: ein Jahr voller Abwechslung."));
	}

	@Test
	void waitsForSomeRides() {
		assertThat(title(rides(0, 9, Bike.ROAD, 500, 1), 0).name()).isEqualTo("Frisch verliebte Wegeseele");
	}

	@Test
	void theLastYearCountsUnlessThereAreOnlyAFewRides() {
		List<RecordingSummary> old = rides(0, 30, Bike.ROAD, 500, 20);

		assertThat(title(Stream.concat(old.stream(), rides(30, 10, Bike.GRAVEL, 500, 1).stream()).toList(), 0))
			.isEqualTo(new RiderTitle("Bergverliebte Schotterseele", "Du und dein Gravelbike: ein Jahr voller Berge."));
		assertThat(title(Stream.concat(old.stream(), rides(30, 9, Bike.GRAVEL, 500, 1).stream()).toList(), 0))
			.isEqualTo(new RiderTitle("Bergverliebte Asphaltseele", "Du und dein Rennrad: so viele Berge."));
	}

	private static RiderTitle title(List<RecordingSummary> rides, double newMeters) {
		return RiderTitle.of(rides, rides.stream().collect(toMap(RecordingSummary::id, _ -> newMeters)), NOW);
	}

	/** Each has 50 km. */
	private static List<RecordingSummary> rides(long firstId, int count, Bike bike, double ascent, int monthsAgo) {
		return LongStream.range(firstId, firstId + count)
			.mapToObj(id -> new RecordingSummary(id, "Fahrt", bike, NOW.minusMonths(monthsAgo), 50_000, ascent, null)).toList();
	}
}
