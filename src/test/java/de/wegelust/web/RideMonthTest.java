package de.wegelust.web;

import de.wegelust.recording.RecordingSummary;
import de.wegelust.routing.Bike;
import de.wegelust.web.RideMonth.Way;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RideMonthTest {

	private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

	@Test
	void ridesAlongTheSameWayAreTogetherWithinAMonth() {
		List<RideMonth> months = RideMonth.group(List.of(ride(5, "2026-05-20T10:00:00Z"), ride(4, "2026-05-10T10:00:00Z"),
			ride(3, "2026-05-05T10:00:00Z"), ride(2, "2026-04-10T10:00:00Z"), ride(1, null)), List.of(List.of(1L, 2L, 3L, 5L)), ZONE);

		assertThat(months).extracting(RideMonth::month).containsExactly(YearMonth.of(2026, 5), YearMonth.of(2026, 4), null);
		assertThat(months.getFirst().ways()).extracting(RideMonthTest::ids).containsExactly(List.of(5L, 3L), List.of(4L));
		assertThat(months.get(1).ways()).extracting(RideMonthTest::ids).containsExactly(List.of(2L));
		assertThat(months.getFirst().distanceMeters()).isEqualTo(12000);
		assertThat(RideMonth.years(months)).containsExactly(2026);
	}

	@Test
	void monthBeginsInTheTimeZoneOfTheUser() {
		assertThat(RideMonth.group(List.of(ride(1, "2026-04-30T23:00:00Z")), List.of(), ZONE))
			.extracting(RideMonth::month).containsExactly(YearMonth.of(2026, 5));
	}

	@Test
	void wayHasTheNameThatIsUsedMost() {
		assertThat(new Way(List.of(named("Umweg"), named("Zur Arbeit"), named("Zur Arbeit"))).name()).isEqualTo("Zur Arbeit");
		assertThat(new Way(List.of(named("Neu"), named("Alt"))).name()).isEqualTo("Neu");
	}

	private static List<Long> ids(Way way) {
		return way.rides().stream().map(RecordingSummary::id).toList();
	}

	private static RecordingSummary ride(long id, @Nullable String startedAt) {
		return new RecordingSummary(id, "Fahrt", Bike.ROAD, startedAt == null ? null : OffsetDateTime.parse(startedAt), id * 1000.0, 10, null);
	}

	private static RecordingSummary named(String name) {
		return new RecordingSummary(1, name, Bike.ROAD, null, 1000, 10, null);
	}
}
