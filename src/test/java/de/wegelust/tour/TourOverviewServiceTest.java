package de.wegelust.tour;

import de.wegelust.geo.Coordinate;
import de.wegelust.tour.TourOverviewService.Line;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class TourOverviewServiceTest {

	private static final Coordinate START = new Coordinate(8, 49);
	private static final List<Coordinate> SHORT = List.of(START, new Coordinate(8.04, 49));
	private static final List<Coordinate> LONG = List.of(START, new Coordinate(8.04, 49), new Coordinate(8.04, 49.05));
	private static final List<Coordinate> NORTH = List.of(START, new Coordinate(8, 49.05));

	@Test
	void mostRiddenTourIsOnTop() {
		assertThat(TourOverviewService.calculate(tours(SHORT, LONG, NORTH), rides(LONG, LONG, NORTH)))
			// a ride along the long tour covers the short one as well
			.extracting(Line::id).containsExactly(3L, 2L, 1L);
		assertThat(TourOverviewService.calculate(tours(SHORT, NORTH), rides(NORTH)))
			.extracting(Line::id).containsExactly(1L, 2L);
	}

	@Test
	void rideAlongPartOfTheTourDoesNotCount() {
		assertThat(TourOverviewService.calculate(tours(NORTH, LONG), rides(SHORT, SHORT)))
			.extracting(Line::id).containsExactly(2L, 1L);
	}

	@Test
	void toursSharingARoadDiffer() {
		Map<Long, Integer> colors = colors(TourOverviewService.calculate(tours(SHORT, LONG, NORTH), rides()));

		assertThat(colors.values()).doesNotHaveDuplicates();
	}

	@Test
	void plansOfTheSameTourShareAColorAndCount() {
		List<Coordinate> shifted = shifted(0.0001);

		List<Line> lines = TourOverviewService.calculate(tours(NORTH, SHORT, shifted), rides());

		assertThat(colors(lines).get(3L)).isEqualTo(colors(lines).get(1L)).isNotEqualTo(colors(lines).get(2L));
		assertThat(lines.getFirst().id()).isEqualTo(2);
	}

	@Test
	void anotherTourDoesNotChangeColors() {
		Map<Long, Integer> before = colors(TourOverviewService.calculate(tours(SHORT, LONG), rides()));

		assertThat(colors(TourOverviewService.calculate(tours(SHORT, LONG, NORTH), rides()))).containsAllEntriesOf(before);
	}

	@Test
	void rideBelongsToATourOnlyIfBothCoverEachOther() {
		assertThat(TourOverviewService.match(TourOverviewService.comparable(tours(SHORT, LONG, NORTH)),
			TourOverviewService.comparable(Map.of(7L, LONG, 8L, SHORT))))
			.isEqualTo(Map.of(1L, List.of(8L), 2L, List.of(7L)));
	}

	@Test
	void ridesAlongTheSameWayShareALine() {
		assertThat(TourOverviewService.groupRides(tours(NORTH, SHORT, NORTH, LONG, SHORT)))
			.extracting(ride -> ride.line().id(), TourOverviewService.RideLine::rides)
			.containsExactlyInAnyOrder(tuple(1L, List.of(1L, 3L)), tuple(2L, List.of(2L, 5L)), tuple(4L, List.of(4L)));
	}

	@Test
	void linesFarApartShareNothing() {
		ComparableLine north = new ComparableLine(NORTH);

		assertThat(north.share(new ComparableLine(List.of(new Coordinate(9, 49), new Coordinate(9, 49.05))))).isZero();
		assertThat(north.share(new ComparableLine(List.of()))).isZero();
		assertThat(new ComparableLine(List.of()).share(north)).isZero();
	}

	@Test
	void lineInTheNextCellIsTheSameWay() {
		ComparableLine north = new ComparableLine(NORTH);

		// cells are 0.00042 degrees wide
		assertThat(north.share(new ComparableLine(shifted(0.0004)))).isEqualTo(1);
		assertThat(north.share(new ComparableLine(shifted(-0.0004)))).isEqualTo(1);
		assertThat(north.share(new ComparableLine(shifted(0.0013)))).isZero();
	}

	private static List<Coordinate> shifted(double degrees) {
		return NORTH.stream().map(point -> new Coordinate(point.lon() + degrees, point.lat())).toList();
	}

	@SafeVarargs
	private static List<ComparableLine> rides(List<Coordinate>... lines) {
		return Stream.of(lines).map(ComparableLine::new).toList();
	}

	private static Map<Long, Integer> colors(List<Line> lines) {
		return lines.stream().collect(Collectors.toMap(Line::id, Line::color));
	}

	@SafeVarargs
	private static Map<Long, List<Coordinate>> tours(List<Coordinate>... lines) {
		Map<Long, List<Coordinate>> tours = new LinkedHashMap<>();
		for (List<Coordinate> line : lines) {
			tours.put(tours.size() + 1L, line);
		}
		return tours;
	}
}
